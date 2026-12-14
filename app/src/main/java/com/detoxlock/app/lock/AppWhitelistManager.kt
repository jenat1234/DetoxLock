package com.detoxlock.app.lock

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.telecom.TelecomManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

data class WhitelistedAppInfo(
    val packageName: String?,
    val label: String,
    val icon: ImageBitmap?,
    val isInstalled: Boolean
)

object AppWhitelistManager {
    const val BRILLIANT_CONNECT_PACKAGE = "com.brilliant.connect.com.bd"
    const val BRILLIANT_ORG_PACKAGE = "org.brilliant.android"

    private val DIALER_AND_INCALL_PACKAGES = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.phone",
        "com.android.incallui",
        "com.android.server.telecom",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.miui.contacts",
        "com.android.contacts",
        "com.oplus.dialer",
        "com.coloros.phonenoareainquiry",
        "com.oneplus.dialer",
        "com.vivo.dialer",
        "com.hihonor.contacts",
        "com.huawei.contacts",
        "com.motorola.dialer"
    )

    // System UI packages needed only for lock screen / incoming call heads-up / volume UI
    private val ESSENTIAL_SYSTEM_PACKAGES = setOf(
        "com.android.systemui"
    )

    fun resolveDefaultDialerPackage(context: Context): String? {
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val defaultDialer = runCatching { telecom?.defaultDialerPackage }.getOrNull()
        if (!defaultDialer.isNullOrBlank()) return defaultDialer

        val dialIntent = Intent(Intent.ACTION_DIAL)
        val resolved = context.packageManager.resolveActivity(dialIntent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName
    }

    fun getWhitelistedPackages(context: Context, includeSystemUi: Boolean = true): Set<String> {
        val set = mutableSetOf(
            context.packageName,
            BRILLIANT_CONNECT_PACKAGE,
            BRILLIANT_ORG_PACKAGE
        )
        resolveDefaultDialerPackage(context)?.let { set.add(it) }
        set.addAll(DIALER_AND_INCALL_PACKAGES)
        if (includeSystemUi) {
            set.addAll(ESSENTIAL_SYSTEM_PACKAGES)
        }
        return set
    }

    fun getLockTaskPackages(context: Context): Array<String> {
        val pm = context.packageManager
        val candidates = mutableSetOf(
            context.packageName,
            BRILLIANT_CONNECT_PACKAGE,
            BRILLIANT_ORG_PACKAGE
        )
        resolveDefaultDialerPackage(context)?.let { candidates.add(it) }
        candidates.addAll(DIALER_AND_INCALL_PACKAGES)

        return candidates.filter { pkg ->
            runCatching {
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
        }.toTypedArray()
    }

    fun isPackageAllowed(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        return getWhitelistedPackages(context, includeSystemUi = true).contains(packageName)
    }

    fun resolveBrilliantPackage(context: Context): String {
        val pm = context.packageManager
        val connectInstalled = runCatching { pm.getPackageInfo(BRILLIANT_CONNECT_PACKAGE, 0); true }.getOrDefault(false)
        if (connectInstalled) return BRILLIANT_CONNECT_PACKAGE
        val orgInstalled = runCatching { pm.getPackageInfo(BRILLIANT_ORG_PACKAGE, 0); true }.getOrDefault(false)
        if (orgInstalled) return BRILLIANT_ORG_PACKAGE
        return BRILLIANT_CONNECT_PACKAGE
    }

    fun getBrilliantInfo(context: Context, fallbackLabel: String): WhitelistedAppInfo {
        return loadAppInfo(context, resolveBrilliantPackage(context), fallbackLabel)
    }

    fun getPhoneInfo(context: Context, fallbackLabel: String): WhitelistedAppInfo {
        val dialerPkg = resolveDefaultDialerPackage(context)
        return if (dialerPkg != null) {
            loadAppInfo(context, dialerPkg, fallbackLabel)
        } else {
            WhitelistedAppInfo(
                packageName = null,
                label = fallbackLabel,
                icon = null,
                isInstalled = false
            )
        }
    }

    fun launchBrilliant(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(resolveBrilliantPackage(context))
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    fun launchPhoneDialer(context: Context): Boolean {
        val dialerPkg = resolveDefaultDialerPackage(context)
        val launchIntent = dialerPkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent(Intent.ACTION_DIAL)
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    private fun loadAppInfo(context: Context, packageName: String, fallbackLabel: String): WhitelistedAppInfo {
        val pm = context.packageManager
        return runCatching {
            val appInfo = pm.getApplicationInfo(packageName, 0)
            val label = pm.getApplicationLabel(appInfo).toString().ifBlank { fallbackLabel }
            val drawable = pm.getApplicationIcon(appInfo)
            WhitelistedAppInfo(
                packageName = packageName,
                label = label,
                icon = drawableToImageBitmap(drawable),
                isInstalled = true
            )
        }.getOrElse {
            WhitelistedAppInfo(
                packageName = packageName,
                label = fallbackLabel,
                icon = null,
                isInstalled = false
            )
        }
    }

    private fun drawableToImageBitmap(drawable: Drawable): ImageBitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap.asImageBitmap()
        }
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 144
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 144
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap.asImageBitmap()
    }
}
