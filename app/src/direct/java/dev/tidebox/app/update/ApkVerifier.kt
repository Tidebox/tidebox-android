package dev.tidebox.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import dev.tidebox.app.data.api.AppRelease
import java.io.File
import java.security.MessageDigest

/** Why a downloaded APK is refused. */
enum class VerifyFailure {
    SIZE,
    CHECKSUM,
    UNREADABLE,
    PACKAGE,
    VERSION,
    SIGNATURE,
}

class VerifyException(val failure: VerifyFailure, message: String) : Exception(message)

/**
 * Checks a downloaded APK before it is handed to the package installer:
 * size and SHA-256 against the server's manifest, then with
 * [PackageManager.getPackageArchiveInfo] that it is this app's package, the
 * announced version, and signed with exactly the certificate(s) the
 * installed app is signed with. Android would refuse another signer
 * anyway; checking first gives a clear message and never shows the user an
 * install prompt for something that is not Tidebox.
 */
object ApkVerifier {

    /** @throws VerifyException */
    fun verify(context: Context, apk: File, release: AppRelease) {
        if (!apk.isFile || apk.length() != release.size) {
            throw VerifyException(VerifyFailure.SIZE, "Size ${apk.length()} instead of ${release.size}")
        }
        val digest = sha256(apk)
        if (!digest.equals(release.sha256, ignoreCase = true)) {
            throw VerifyException(VerifyFailure.CHECKSUM, "SHA-256 $digest instead of ${release.sha256}")
        }

        val pm = context.packageManager
        val archive = archiveInfo(pm, apk)
            ?: throw VerifyException(VerifyFailure.UNREADABLE, "Not an APK Android can read")
        if (archive.packageName != context.packageName) {
            throw VerifyException(VerifyFailure.PACKAGE, "Package ${archive.packageName} instead of ${context.packageName}")
        }
        if (archive.longVersionCode != release.versionCode || archive.longVersionCode <= installedVersionCode(context)) {
            throw VerifyException(VerifyFailure.VERSION, "versionCode ${archive.longVersionCode}")
        }

        val installed = installedInfo(pm, context.packageName)
        val mine = signerDigests(installed)
        val theirs = signerDigests(archive)
        if (mine.isEmpty() || theirs != mine) {
            throw VerifyException(VerifyFailure.SIGNATURE, "Signed by $theirs, the app by $mine")
        }
        // The server names the certificate too: a mismatch means its manifest is wrong.
        if (release.signingCertSha256.isNotBlank() && release.signingCertSha256.lowercase() !in theirs) {
            throw VerifyException(VerifyFailure.SIGNATURE, "The manifest names ${release.signingCertSha256}")
        }
    }

    fun installedVersionCode(context: Context): Long =
        installedInfo(context.packageManager, context.packageName).longVersionCode

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    private fun installedInfo(pm: PackageManager, packageName: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    /**
     * SHA-256 of the certificates that sign the package now: every signer
     * when there are several, otherwise the current certificate of the
     * signing lineage (the last entry of the history; earlier ones are
     * certificates the key was rotated away from).
     */
    private fun signerDigests(info: PackageInfo): Set<String> {
        val signing = info.signingInfo ?: return emptySet()
        val certs: Array<Signature> = if (signing.hasMultipleSigners()) {
            signing.apkContentsSigners ?: emptyArray()
        } else {
            signing.signingCertificateHistory?.lastOrNull()?.let { arrayOf(it) } ?: emptyArray()
        }
        return certs.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex() }.toSet()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
