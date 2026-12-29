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

#ifndef KLICK_R_COLOR_MATCHER_HPP
#define KLICK_R_COLOR_MATCHER_HPP

#include "color_matching_result.hpp"
#include "../../images/condition_image.hpp"
#include "../../images/screen_image.hpp"

namespace smartautoclicker {

    /** Tolerance thresholds for per-pixel HSV color matching (OpenCV ranges: H [0, 180], S/V [0, 255]). */
    struct HsvTolerance {
        int hueTolerance = 10;
        int saturationTolerance = 40;
        int valueTolerance = 40;
        double minMatchedRatio = 0.8;
    };

    class ColorMatcher {

    private:
        ColorMatchingResult currentMatchingResult;

    public:
        void reset();
        static bool isRoiValidForMatching(const cv::Rect& screenRoi, const cv::Rect& roi);
        void matchColor(
                const ScreenImage& screenImage,
                const cv::Scalar& conditionColor,
                const cv::Rect& detectionArea,
                int threshold);
        void matchColorHsv(
                const ScreenImage& screenImage,
                const cv::Scalar& conditionColor,
                const cv::Rect& detectionArea,
                const HsvTolerance& tolerance);

        ColorMatchingResult* getMatchingResults();

    };
}

#endif //KLICK_R_COLOR_MATCHER_HPP
