/*
 * Copyright (C) 2026 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <opencv2/imgproc/imgproc.hpp>
#include <opencv2/imgproc/imgproc_c.h>

#include "color_matcher.hpp"
#include "../../../logs/log.h"
#include "../../../utils/roi.h"


using namespace smartautoclicker;


void ColorMatcher::reset() {
    currentMatchingResult.reset();
}

ColorMatchingResult *ColorMatcher::getMatchingResults() {
    return &currentMatchingResult;
}

bool ColorMatcher::isRoiValidForMatching(const cv::Rect& screenRoi, const cv::Rect& roi) {
    if (roi.width <= 0 || roi.height <= 0 || !isRoiContainsOrEquals(screenRoi, roi)) {
        LOGD("Detector", "Can't detect color, detection area (x=%d, y=%d, w=%d, h=%d) is not contained in screen (w=%d, h=%d)",
             roi.x, roi.y, roi.width, roi.height,
             screenRoi.width, screenRoi.height);
        return false;
    }

    return true;
}

void ColorMatcher::matchColor(
        const ScreenImage& screenImage,
        const cv::Scalar& conditionColor,
        const cv::Rect& detectionArea,
        int threshold
) {

    // Crop the color screen image to get only the detection area
    cv::Mat screenCroppedColorMat = screenImage.cropColor(detectionArea);
    if (screenCroppedColorMat.empty()) {
        LOGE("ColorMatcher", "screenCroppedColorMat is empty after cropping.");
        return;
    }

    // Compute the difference between each channel color (RGB)
    auto imageColorMeans = mean(screenCroppedColorMat);
    double diff = 0;
    for (int i = 0; i < 3; i++) {
        diff += abs(imageColorMeans.val[i] - conditionColor.val[i]);
    }
    diff = diff / (255 * 3);

    currentMatchingResult.updateResults(detectionArea, diff);

    // If the colors are OK, the result is valid
    if ((diff * 100) <= threshold) currentMatchingResult.markResultAsDetected();
}

void ColorMatcher::matchColorHsv(
        const ScreenImage& screenImage,
        const cv::Scalar& conditionColor,
        const cv::Rect& detectionArea,
        const HsvTolerance& tolerance
) {
    cv::Mat screenCroppedHsvMat = screenImage.cropHsv(detectionArea);
    if (screenCroppedHsvMat.empty() || screenCroppedHsvMat.rows <= 0 || screenCroppedHsvMat.cols <= 0) {
        LOGE("ColorMatcher", "screenCroppedHsvMat is empty after cropping.");
        return;
    }
    if (screenCroppedHsvMat.type() != CV_8UC3) {
        LOGE("ColorMatcher", "screenCroppedHsvMat has unexpected type: %d", screenCroppedHsvMat.type());
        return;
    }

    const size_t totalPixels = static_cast<size_t>(screenCroppedHsvMat.rows)
            * static_cast<size_t>(screenCroppedHsvMat.cols);
    if (totalPixels == 0) {
        LOGE("ColorMatcher", "screenCroppedHsvMat has zero pixels.");
        return;
    }

    const int hueTol = std::max(0, std::min(tolerance.hueTolerance, 90));
    const int satTol = std::max(0, std::min(tolerance.saturationTolerance, 255));
    const int valTol = std::max(0, std::min(tolerance.valueTolerance, 255));
    const double minRatio = std::max(0.0, std::min(tolerance.minMatchedRatio, 1.0));

    auto clampByte = [](double value) -> uchar {
        return static_cast<uchar>(std::max(0.0, std::min(std::round(value), 255.0)));
    };
    cv::Mat targetRgb(1, 1, CV_8UC3, cv::Scalar(
            clampByte(conditionColor.val[0]),
            clampByte(conditionColor.val[1]),
            clampByte(conditionColor.val[2])));
    cv::Mat targetHsv;
    cv::cvtColor(targetRgb, targetHsv, cv::COLOR_RGB2HSV);
    const cv::Vec3b target = targetHsv.at<cv::Vec3b>(0, 0);
    const int targetH = static_cast<int>(target[0]);
    const int targetS = static_cast<int>(target[1]);
    const int targetV = static_cast<int>(target[2]);

    size_t matchedPixels = 0;
    for (int y = 0; y < screenCroppedHsvMat.rows; ++y) {
        const cv::Vec3b* row = screenCroppedHsvMat.ptr<cv::Vec3b>(y);
        for (int x = 0; x < screenCroppedHsvMat.cols; ++x) {
            const cv::Vec3b& pixel = row[x];
            const int rawHueDiff = std::abs(static_cast<int>(pixel[0]) - targetH);
            const int hueDiff = std::min(rawHueDiff, 180 - rawHueDiff);
            const int satDiff = std::abs(static_cast<int>(pixel[1]) - targetS);
            const int valDiff = std::abs(static_cast<int>(pixel[2]) - targetV);

            if (hueDiff <= hueTol && satDiff <= satTol && valDiff <= valTol) {
                ++matchedPixels;
            }
        }
    }

    const double matchedRatio = static_cast<double>(matchedPixels) / static_cast<double>(totalPixels);
    currentMatchingResult.updateResults(detectionArea, 1.0 - matchedRatio);

    if (matchedRatio >= minRatio) {
        currentMatchingResult.markResultAsDetected();
    }
}
