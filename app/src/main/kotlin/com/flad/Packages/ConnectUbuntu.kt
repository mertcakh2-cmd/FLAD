package com.flad.Packages

import android.content.Context
import java.io.File

object ConnectUbuntu {

    fun isInstalled(context: Context): Boolean {
        val rootfs = File(context.filesDir, "ubuntu-rootfs")

        val bash = File(rootfs, "bin/bash")

        val proot = File(context.filesDir, "usr/bin/proot")

        return bash.exists() && proot.exists()
    }

    fun getRootfs(context: Context): File {
        return File(context.filesDir, "ubuntu-rootfs")
    }

    fun getProot(context: Context): File {
        return File(context.filesDir, "usr/bin/proot")
    }

    fun startUbuntu(context: Context): Process {

        check(isInstalled(context)) {
            "Ubuntu rootfs or PRoot binary is missing."
        }

        val rootfs = getRootfs(context)
        val proot = getProot(context)

        return ProcessBuilder(
            proot.absolutePath,
            "-0",
            "-r",
            rootfs.absolutePath,
            "-w",
            "/root",
            "/usr/bin/env",
            "-i",
            "HOME=/root",
            "TERM=xterm-256color",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "/bin/bash",
            "--login"
        )
            .redirectErrorStream(true)
            .start()
    }
}
