package dev.puppyos.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.compose.ui.graphics.Color

internal data class Destination(val icon: Symbol, val title: String, val action: String, val detail: String = "")

internal enum class Category(
    val title: String, val subtitle: String, val icon: Symbol, val ink: Color, val tint: Color,
    val terms: String = ""
) {
    Network("Network & internet", "Wi-Fi, mobile, hotspot", Symbol.Wifi, Color.White, Color(0xff5ca3fb)),
    Connected("Connected devices", "Bluetooth, pairing", Symbol.Devices, Color.White, Color(0xff9d95e6)),
    Apps("Apps", "Recent apps, default apps", Symbol.Apps, Color(0xffe33759), Color(0xffffd6dc)),
    Notifications("Notifications", "Notification history, conversations", Symbol.Bell, Color(0xffbf450f), Color(0xffffd6c2)),
    Battery("Battery", "Power usage and battery saver", Symbol.Battery, Color(0xff1d7b46), Color(0xffc9e6d3)),
    Puppy("Your puppy", "Puppy sounds, greetings, care reminders", Symbol.Paw, Chestnut, Color(0xfff8dac0),
        "dog pet bark sound happy unlock greeting food play nap"),
    WallDisplays("Wall displays", "Air quality, clock format, weather location", Symbol.Sun, Color(0xff1f7062), Color(0xffcdeee6),
        "aqi pm2.5 air quality clock 12h 24h weather forecast city location กรุงเทพ อากาศ นาฬิกา พยากรณ์"),
    Controls("Control center", "Brightness, volume, auto-rotate", Symbol.Controls, Color(0xff116c8e), Color(0xffcceef8),
        "adaptive rotation bark sound quick settings"),
    Developer("Developer Mode", "Test incoming calls", Symbol.Code, Color(0xff4556b6), Periwinkle,
        "simulation simulate preview ringtone phone lock screen paw slider นักพัฒนา ทดสอบ สายเข้า"),
    Sound("Sound & vibration", "Volume, ringtones, modes", Symbol.Volume, Color(0xff8156c1), Lavender),
    Display("Display", "Screen timeout, dark theme, contrast", Symbol.Sun, Color(0xffa36408), Color(0xffffe9b4)),
    Security("Security & privacy", "Screen lock, permissions", Symbol.Shield, Color(0xff21736c), Color(0xffcdeee6)),
    Storage("Storage", "Space, files and apps", Symbol.Storage, Color(0xff3262a1), Periwinkle),
    System("System", "Home app, language and accessibility", Symbol.Home, Color(0xff994572), Color(0xfff7d9ec)),
    About("About this device", Build.MODEL, Symbol.Info, Color(0xff345897), Periwinkle, "android version update"),
    All("All Android settings", "More device and account settings", Symbol.Controls, Graphite, Color(0xffe5e2ed))
}

internal data class DeviceStatus(
    val wifi: String = "", val operator: String = "", val sim: String = "",
    val airplane: String = "", val battery: String = "", val saver: String = ""
)

internal fun Context.deviceStatus(): DeviceStatus {
    val cm = getSystemService(ConnectivityManager::class.java)
    val phone = getSystemService(TelephonyManager::class.java)
    val battery = getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val connected = cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    return DeviceStatus(
        wifi = when {
            connected -> "Connected"
            Settings.Global.getInt(contentResolver, Settings.Global.WIFI_ON, 0) == 0 -> "Off"
            else -> "Not connected"
        },
        operator = phone?.networkOperatorName.orEmpty(),
        sim = phone?.simOperatorName.orEmpty(),
        airplane = if (Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) "On" else "Off",
        battery = if (battery in 0..100) "$battery%" else "",
        saver = if (getSystemService(PowerManager::class.java).isPowerSaveMode) "On" else "Off"
    )
}

internal fun Category.links(status: DeviceStatus): List<Destination> = when (this) {
    Category.Network -> listOf(
        Destination(Symbol.Wifi, "Wi-Fi", Settings.ACTION_WIFI_SETTINGS, status.wifi),
        Destination(Symbol.Mobile, "Mobile network", Settings.ACTION_DATA_ROAMING_SETTINGS, status.operator),
        Destination(Symbol.Hotspot, "Hotspot & tethering", "android.settings.TETHER_SETTINGS"),
        Destination(Symbol.Airplane, "Airplane mode", Settings.ACTION_AIRPLANE_MODE_SETTINGS, status.airplane),
        Destination(Symbol.Sim, "SIMs", "android.settings.MOBILE_NETWORK_LIST", status.sim),
        Destination(Symbol.Controls, "Data usage", "android.settings.DATA_USAGE_SETTINGS"),
        Destination(Symbol.Lock, "VPN", Settings.ACTION_VPN_SETTINGS),
        Destination(Symbol.Wifi, "More network settings", Settings.ACTION_WIRELESS_SETTINGS)
    )
    Category.Connected -> listOf(
        Destination(Symbol.Bluetooth, "Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS, "Paired and available devices"),
        Destination(Symbol.Devices, "Pair new device", "android.settings.BLUETOOTH_PAIRING_SETTINGS"),
        Destination(Symbol.Wifi, "Cast", Settings.ACTION_CAST_SETTINGS),
        Destination(Symbol.Controls, "Printing", Settings.ACTION_PRINT_SETTINGS)
    )
    Category.Apps -> listOf(
        Destination(Symbol.Apps, "All apps", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
        Destination(Symbol.Controls, "Default apps", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Destination(Symbol.Home, "Home app", Settings.ACTION_HOME_SETTINGS),
        Destination(Symbol.Shield, "Usage access", Settings.ACTION_USAGE_ACCESS_SETTINGS)
    )
    Category.Notifications -> listOf(
        Destination(Symbol.Bell, "App notifications", "android.settings.ALL_APPS_NOTIFICATION_SETTINGS"),
        Destination(Symbol.Controls, "Notification history", "android.settings.NOTIFICATION_HISTORY"),
        Destination(Symbol.Lock, "Lock screen notifications", "android.settings.LOCK_SCREEN_NOTIFICATIONS_SETTINGS"),
        Destination(Symbol.Bell, "More notification settings", "android.settings.NOTIFICATION_SETTINGS")
    )
    Category.Battery -> listOf(
        Destination(Symbol.Battery, "Battery usage", "android.intent.action.POWER_USAGE_SUMMARY", status.battery),
        Destination(Symbol.Moon, "Battery saver", Settings.ACTION_BATTERY_SAVER_SETTINGS, status.saver),
        Destination(Symbol.Apps, "Battery optimization", Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    )
    Category.Sound -> listOf(
        Destination(Symbol.Volume, "Sound & vibration", Settings.ACTION_SOUND_SETTINGS, "Volume, ringtone and alerts"),
        Destination(Symbol.Moon, "Modes", "android.settings.ZEN_MODE_SETTINGS", "Do Not Disturb")
    )
    Category.Display -> listOf(
        Destination(Symbol.Sun, "Display settings", Settings.ACTION_DISPLAY_SETTINGS, "Brightness, font and display size"),
        Destination(Symbol.Moon, "Dark theme", "android.settings.DARK_THEME_SETTINGS"),
        Destination(Symbol.Sun, "Color contrast", "android.settings.ACCESSIBILITY_COLOR_CONTRAST_SETTINGS"),
        Destination(Symbol.Controls, "Screen timeout", "android.settings.SCREEN_TIMEOUT_SETTINGS"),
        Destination(Symbol.Lock, "Lock screen", "android.settings.LOCK_SCREEN_SETTINGS")
    )
    Category.Security -> listOf(
        Destination(Symbol.Lock, "Security & screen lock", Settings.ACTION_SECURITY_SETTINGS),
        Destination(Symbol.Shield, "Privacy", Settings.ACTION_PRIVACY_SETTINGS),
        Destination(Symbol.Controls, "Privacy controls", "android.settings.PRIVACY_CONTROLS")
    )
    Category.Storage -> listOf(
        Destination(Symbol.Storage, "Internal storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        Destination(Symbol.Apps, "Manage apps", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)
    )
    Category.System -> listOf(
        Destination(Symbol.Home, "Home app", Settings.ACTION_HOME_SETTINGS),
        Destination(Symbol.Controls, "Accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS),
        Destination(Symbol.Devices, "Languages", Settings.ACTION_LOCALE_SETTINGS),
        Destination(Symbol.Sun, "Date & time", Settings.ACTION_DATE_SETTINGS),
        Destination(Symbol.Apps, "All Android settings", Settings.ACTION_SETTINGS)
    )
    Category.About -> listOf(
        Destination(Symbol.Paw, Build.MODEL, Settings.ACTION_DEVICE_INFO_SETTINGS, "PuppyOS system preview"),
        Destination(Symbol.Info, "Android version", Settings.ACTION_DEVICE_INFO_SETTINGS, Build.VERSION.RELEASE),
        Destination(Symbol.Shield, "Android security update", Settings.ACTION_DEVICE_INFO_SETTINGS, Build.VERSION.SECURITY_PATCH)
    )
    Category.All, Category.Puppy, Category.WallDisplays, Category.Controls, Category.Developer -> emptyList()
}

private fun String.searchable() = lowercase().filter { it.isLetterOrDigit() }

internal fun Category.matchingLink(query: String, status: DeviceStatus): Destination? {
    val term = query.searchable()
    if (term.isEmpty() || title.searchable().contains(term)) return null
    return links(status).firstOrNull {
        it.title.searchable().contains(term) || it.detail.searchable().contains(term)
    }
}

internal fun Category.matches(query: String, status: DeviceStatus): Boolean {
    if (query.isBlank()) return true
    val term = query.searchable()
    return term.isNotEmpty() && (listOf(title, subtitle, terms).any { it.searchable().contains(term) }
        || matchingLink(query, status) != null)
}
