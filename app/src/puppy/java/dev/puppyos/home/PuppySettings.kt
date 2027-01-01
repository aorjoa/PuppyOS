package dev.puppyos.home

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Settings.System as Display
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

class PuppySettings : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enablePuppyNavigation()
        val initial = when (intent.getStringExtra(SETTINGS_SECTION)) {
            SECTION_WALL_DISPLAYS -> Category.WallDisplays
            else -> null
        }
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Blue, surface = Shell, onSurface = Coal)) {
                SettingsLayout(
                    startInControls = intent.action == CONTROLS,
                    initialCategory = initial,
                    exit = ::finish,
                    open = { open(it) },
                    controls = { wide, settings -> Controls(wide, settings) },
                    puppy = { PuppyPreferences() },
                    wallDisplays = { WallDisplayPreferences() }
                )
            }
        }
    }

    private fun open(action: String, uri: String? = null) {
        val target = Intent(action)
        // Home and default apps are managed by Android's role controller.
        if (action != Settings.ACTION_HOME_SETTINGS && action != Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) {
            target.setPackage("com.android.settings")
        }
        if (uri != null) target.data = uri.toUri()
        try {
            startActivity(target)
        } catch (_: ActivityNotFoundException) {
            if (action != Settings.ACTION_SETTINGS) open(Settings.ACTION_SETTINGS)
            else Toast.makeText(this, "Settings unavailable", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Android restricted this setting", Toast.LENGTH_SHORT).show()
        }
    }

    private fun read(name: String) = Display.getInt(contentResolver, name, 0)

    private fun write(name: String, value: Int): Boolean {
        if (Display.canWrite(this)) {
            try {
                if (Display.putInt(contentResolver, name, value)) return true
            } catch (_: SecurityException) {
                // The Settings permission can be revoked while this activity is open.
            }
        }
        open(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:$packageName")
        return false
    }

    @Composable
    private fun Controls(wide: Boolean, showSettings: () -> Unit) {
        val audio = remember { getSystemService(AudioManager::class.java) }
        val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        var brightness by remember { mutableIntStateOf(0) }
        var volume by remember { mutableIntStateOf(0) }
        var adaptive by remember { mutableStateOf(false) }
        var rotation by remember { mutableStateOf(false) }
        var writable by remember { mutableStateOf(false) }
        var internet by remember { mutableStateOf("Offline") }
        LifecycleResumeEffect(Unit) {
            writable = Display.canWrite(this@PuppySettings)
            brightness = read(Display.SCREEN_BRIGHTNESS).coerceIn(1, 255)
            adaptive = read(Display.SCREEN_BRIGHTNESS_MODE) == Display.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            rotation = read(Display.ACCELEROMETER_ROTATION) == 1
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val cm = getSystemService(ConnectivityManager::class.java)
            val network = cm.getNetworkCapabilities(cm.activeNetwork)
            internet = when {
                network == null -> "Offline"
                network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
                else -> "Connected"
            }
            onPauseOrDispose {}
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Shortcut(Symbol.Wifi, "Internet", internet, Periwinkle, Modifier.weight(1f)) {
                open(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            }
            Shortcut(Symbol.Bluetooth, "Bluetooth", "Pair devices", Lavender, Modifier.weight(1f)) {
                open(Settings.ACTION_BLUETOOTH_SETTINGS)
            }
        }
        Group {
            if (!writable) {
                Link(Symbol.Sun, "Allow display changes", Apricot) {
                    open(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:$packageName")
                }
            }
            Level("Brightness", Symbol.Sun, brightness, 1, 255, writable && !adaptive) {
                if (write(Display.SCREEN_BRIGHTNESS, it)) brightness = it
            }
            Toggle("Adaptive brightness", adaptive, enabled = writable) {
                if (write(Display.SCREEN_BRIGHTNESS_MODE, if (it) 1 else 0)) adaptive = it
            }
            DividerLine()
            Level("Media volume", Symbol.Volume, volume, 0, maxVolume, !audio.isVolumeFixed) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0)
                volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
        }
        Group {
            Toggle("Auto-rotate", rotation, "Resets when the emulator starts", enabled = writable) {
                if (write(Display.ACCELEROMETER_ROTATION, if (it) 1 else 0)) rotation = it
            }
            DividerLine()
            SoundSwitch()
        }
        if (!wide) Link(Symbol.Paw, "Settings", Apricot, onClick = showSettings)
    }

    @Composable
    private fun SoundSwitch() {
        val prefs = remember { getSharedPreferences("sounds", Context.MODE_PRIVATE) }
        var enabled by remember { mutableStateOf(prefs.getBoolean("woof", true)) }
        LifecycleResumeEffect(Unit) {
            enabled = prefs.getBoolean("woof", true)
            onPauseOrDispose {}
        }
        Toggle("Puppy sounds", enabled, "Bark and happy petting sounds") {
            prefs.edit().putBoolean("woof", it).apply()
            enabled = it
        }
    }

    @Composable
    private fun PuppyPreferences() {
        val prefs = remember { getSharedPreferences("sounds", MODE_PRIVATE) }
        var greet by remember { mutableStateOf(prefs.getBoolean("greet", true)) }
        var reminders by remember { mutableStateOf(remindersOn()) }
        LifecycleResumeEffect(Unit) {
            greet = prefs.getBoolean("greet", true)
            reminders = remindersOn()
            onPauseOrDispose {}
        }
        fun enableReminders() {
            reminders = setReminders(true)
            if (!reminders) {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
            if (allowed) enableReminders() else {
                Toast.makeText(this, "Care reminders are off", Toast.LENGTH_SHORT).show()
            }
        }
        Group {
            SoundSwitch()
            DividerLine()
            Toggle("Unlock greeting", greet, "Stretch after you unlock Home") {
                prefs.edit().putBoolean("greet", it).apply()
                greet = it
            }
            DividerLine()
            Toggle("Care reminders", reminders, "Quiet alerts for food, play and rest") { on ->
                if (!on) reminders = setReminders(false)
                else if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else enableReminders()
            }
        }
    }

    @Composable
    private fun WallDisplayPreferences() {
        val scope = rememberCoroutineScope()
        var data by remember { mutableStateOf(WallGadgetStore.load(applicationContext)) }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LifecycleResumeEffect(Unit) {
            data = WallGadgetStore.load(applicationContext)
            onPauseOrDispose {}
        }
        LaunchedEffect(Unit) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
        fun refresh(base: WallGadgetData = data) {
            data = base.copy(loading = true, error = null)
            scope.launch {
                val updated = WallGadgetService.refresh(base)
                data = updated
                WallGadgetStore.save(applicationContext, updated)
            }
        }

        val (aqiLabel, aqiColorInt) = WallGadgetDefaults.aqiCategory(data.aqi)
        val aqiColor = Color(aqiColorInt)
        val cal = remember(nowMs) { Calendar.getInstance().apply { timeInMillis = nowMs } }
        val clockStr = remember(nowMs, data.use24Hour) {
            val pattern = if (data.use24Hour) "HH:mm:ss" else "h:mm:ss a"
            SimpleDateFormat(pattern, Locale.US).format(cal.time)
        }
        val dateStr = remember(nowMs) {
            SimpleDateFormat("EEE, MMM d", Locale.US).format(cal.time).uppercase(Locale.US)
        }
        val teal = Color(0xff1f7062)

        // Live preview & refresh card
        Group {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(data.city.name, color = Coal, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("$clockStr · $dateStr", color = Graphite, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                    Surface(
                        onClick = { refresh() },
                        enabled = !data.loading,
                        shape = CircleShape,
                        color = Color(0xffe4f5f0),
                        border = BorderStroke(1.dp, teal.copy(alpha = .35f))
                    ) {
                        Text(
                            if (data.loading) "Updating..." else "Refresh",
                            color = teal,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xff14181e),
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("AIR QUALITY", color = Color(0xff9aa7b4), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${data.aqi}", color = aqiColor, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text(aqiLabel, color = aqiColor, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(bottom = 4.dp), maxLines = 1)
                            }
                            Text(
                                "PM2.5 ${data.pm25.roundToInt()} · PM10 ${data.pm10.roundToInt()} µg/m³",
                                color = Color(0xffcfd8e3),
                                fontSize = 10.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xff14181e),
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("WEATHER", color = Color(0xff9aa7b4), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text("${data.tempC}°C", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "${WallGadgetDefaults.weatherCondition(data.weatherCode)} · ${data.humidity}%",
                                color = Color(0xffcfd8e3),
                                fontSize = 10.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0x0f312a23),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        for (day in data.forecast.take(3)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(day.dayLabel, color = Graphite, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("${day.maxTempC}° / ${day.minTempC}°", color = Coal, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    WallGadgetDefaults.weatherCondition(day.weatherCode),
                                    color = Graphite,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                if (data.error != null) {
                    Text(data.error!!, color = Color(0xffb85124), fontSize = 11.5.sp)
                }
            }
        }

        // Clock format
        Group {
            Toggle(
                name = "24-hour clock",
                checked = data.use24Hour,
                detail = if (data.use24Hour) "Showing 24-hour time (e.g. 23:44)" else "Showing 12-hour AM/PM time (e.g. 11:44 PM)"
            ) { is24 ->
                val next = data.copy(use24Hour = is24)
                data = next
                WallGadgetStore.save(applicationContext, next)
            }
        }

        // Location picker
        Group {
            Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
                Text(
                    "Location",
                    color = Coal,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                )
                Text(
                    "Used for live air quality and weather forecast on the living room wall",
                    color = Graphite,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp)
                )
                WallGadgetDefaults.presetCities.forEachIndexed { index, city ->
                    if (index > 0) DividerLine()
                    val selected = city.name == data.city.name
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.RadioButton) {
                                val next = data.copy(city = city)
                                WallGadgetStore.save(applicationContext, next)
                                refresh(next)
                            }
                            .padding(horizontal = 18.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            city.name,
                            color = if (selected) teal else Coal,
                            fontSize = 15.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (selected) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xffe4f5f0),
                                border = BorderStroke(1.dp, teal.copy(alpha = .4f))
                            ) {
                                Text(
                                    "Active",
                                    color = teal,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White)
        .padding(vertical = 2.dp), content = content)
}

@Composable
internal fun DividerLine() {
    HorizontalDivider(Modifier.padding(horizontal = 19.dp), color = Rule)
}

@Composable
private fun Shortcut(symbol: Symbol, name: String, detail: String, tint: Color,
                     modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(tint)
        .clickable(role = Role.Button, onClick = onClick).padding(18.dp)) {
        IconLine(symbol, if (symbol == Symbol.Bluetooth) Color(0xff644eb4) else Blue)
        Spacer(Modifier.height(20.dp))
        Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = Graphite, fontSize = 13.sp)
    }
}

@Composable
internal fun Link(symbol: Symbol, name: String, tint: Color, detail: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(40.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
            IconLine(symbol, Coal)
        }
        Description(name, detail)
        IconLine(Symbol.Chevron, Graphite)
    }
}

@Composable
internal fun RowScope.Description(name: String, detail: String?) {
    Column(Modifier.weight(1f)) {
        Text(name, fontSize = 16.5.sp, lineHeight = 21.sp, color = Coal, letterSpacing = (-.4).sp, fontWeight = FontWeight.SemiBold)
        if (detail != null) Text(detail, fontSize = 13.5.sp, letterSpacing = (-.15).sp, color = Graphite, lineHeight = 18.sp)
    }
}

@Composable
internal fun Toggle(name: String, checked: Boolean, detail: String? = null,
                   enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Description(name, detail)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun Level(label: String, icon: Symbol, current: Int, low: Int, high: Int,
                  enabled: Boolean, update: (Int) -> Unit) {
    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconLine(icon, Blue)
            Description(label, null)
            Text("${(current * 100f / high).roundToInt()}%", color = Blue, fontWeight = FontWeight.SemiBold)
        }
        Slider(current.toFloat(), { update(it.roundToInt()) }, valueRange = low.toFloat()..high.toFloat(),
            enabled = enabled, modifier = Modifier.semantics { contentDescription = label })
    }
}
