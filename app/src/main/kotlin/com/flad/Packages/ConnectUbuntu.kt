package com.flad.Packages

import android.content.Context
import java.io.File

object ConnectUbuntu {

    fun getRootfs(context: Context): File {
        return File(context.filesDir, "ubuntu-rootfs")
    }

    fun getProot(context: Context): File {
        return File(context.filesDir, "usr/bin/proot")
    }

    fun isInstalled(context: Context): Boolean {

        val rootfs = getRootfs(context)
        val proot = getProot(context)

        return File(rootfs, ".flad-installed").exists() &&
                File(rootfs, "bin/bash").exists() &&
                proot.exists() &&
                proot.canExecute()
    }

    fun startUbuntu(context: Context): Process {

        check(isInstalled(context)) {
            "Ubuntu or PRoot is not installed."
        }

        val rootfs = getRootfs(context)
        val proot = getProot(context)

        val temporaryDirectory = File(context.cacheDir, "proot-tmp")
        temporaryDirectory.mkdirs()

        val process = ProcessBuilder(
            proot.absolutePath,
            "-0",
            "-r",
            rootfs.absolutePath,
            "-w",
            "/root",
            "-b",
            "/dev",
            "-b",
            "/proc",
            "-b",
            "/sys",
            "-b",
            "/tmp",
            "/usr/bin/env",
            "-i",
            "HOME=/root",
            "USER=root",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "/bin/bash",
            "--login"
        )

        process.environment()["PROOT_TMP_DIR"] =
            temporaryDirectory.absolutePath

        return process.redirectErrorStream(true).start()
    }
}
