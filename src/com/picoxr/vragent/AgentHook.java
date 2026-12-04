package com.picoxr.vragent;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class AgentHook implements IXposedHookLoadPackage {

    private static final String TAG = "VrAgentHook";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (lp == null || lp.packageName == null) return;

        if ("com.iflytek.inputmethod.pico".equals(lp.packageName)) {
            ImeVoiceBridge.install(lp.classLoader);
            return;
        }

        if ("com.picovr.systemext".equals(lp.packageName)) {
            // M2: controller shortcut. Kept as a placeholder so the module can
            // already declare the SystemExt scope.
            XposedBridge.log(TAG + ": systemext loaded (controller shortcut not installed yet)");
        }
    }
}
