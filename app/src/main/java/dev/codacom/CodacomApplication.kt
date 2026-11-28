package dev.codacom

import android.app.Application
import java.io.File

/**
 * Apache MINA SSHD resolves `user.home` and `java.io.tmpdir` through
 * `System.getProperty`, which Android leaves unset. Without these values the
 * SSH client fails in a static initializer, so they are provided here, before
 * any SSH code runs.
 */
class CodacomApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (System.getProperty("user.home").isNullOrBlank()) {
            System.setProperty("user.home", filesDir.absolutePath)
        }
        val tmp = System.getProperty("java.io.tmpdir")
        if (tmp.isNullOrBlank() || !File(tmp).let { it.isDirectory && it.canWrite() }) {
            System.setProperty("java.io.tmpdir", cacheDir.absolutePath)
        }
    }
}
