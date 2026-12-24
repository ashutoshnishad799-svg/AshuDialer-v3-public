package com.ashudialer.app.telecom

/** If Shizuku is running and has allowed this app, grants the app's own permissions without prompts. */
object AutoGrant {
    fun run(context: android.content.Context) = Thread {
        runCatching {
            Thread.sleep(3000) // the Shizuku binder arrives shortly after start
            val pkg = context.packageName
            val perms = context.packageManager
                .getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty()
            val cmd = "exec >/dev/null 2>&1;" + perms.joinToString(";") { "pm grant $pkg $it" } +
                ";appops set $pkg SYSTEM_ALERT_WINDOW allow;appops set $pkg 10020 allow;appops set $pkg 10021 allow"
            val method = Class.forName("rikka.shizuku.Shizuku").getDeclaredMethod(
                "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
            )
            method.isAccessible = true
            (method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process).waitFor()
        }
    }.start()
}
