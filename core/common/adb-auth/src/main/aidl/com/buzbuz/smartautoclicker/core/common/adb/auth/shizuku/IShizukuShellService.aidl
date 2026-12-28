package com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku;

import android.os.Bundle;

interface IShizukuShellService {
    /** Required by Shizuku UserService contract (maps to internal transaction 16777115). */
    void destroy() = 16777114;

    Bundle runCommand(String command) = 1;
}
