package dev.puppyos.home

import android.content.Context
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

internal data class CitySpot(
    val name: String,
    val latitude: Double,
    val longitude: Double
)

internal data class ForecastDay(
    val dayLabel: String,
    val weatherCode: Int,
    val maxTempC: Int,
    val minTempC: Int
)

internal data class WallGadgetData(
    val city: CitySpot = WallGadgetDefaults.defaultCity(),
    val use24Hour: Boolean = false,
    val aqi: Int = 32,
    val pm25: Double = 7.0,
    val pm10: Double = 14.0,
    val tempC: Int = 26,
    val weatherCode: Int = 2,
    val humidity: Int = 62,
    val isDay: Boolean = true,
    val forecast: List<ForecastDay> = WallGadgetDefaults.defaultForecast(),
    val updatedAtMs: Long = 0L,
    val loading: Boolean = false,
    val error: String? = null
)

internal enum class WeatherIconKind { Sun, PartlyCloudy, Cloudy, Rain, Storm, Snow }

internal object WallGadgetDefaults {
    val presetCities: List<CitySpot> = listOf(
        CitySpot("Bangkok", 13.7563, 100.5018),
        CitySpot("Chiang Mai", 18.7883, 98.9853),
        CitySpot("Phuket", 7.8804, 98.3923),
        CitySpot("Tokyo", 35.6762, 139.6503),
        CitySpot("Singapore", 1.3521, 103.8198),
        CitySpot("Seoul", 37.5665, 126.9780),
        CitySpot("London", 51.5072, -0.1276),
        CitySpot("New York", 40.7128, -74.0060),
        CitySpot("San Francisco", 37.7749, -122.4194)
    )

    fun defaultCity(tzId: String = TimeZone.getDefault().id): CitySpot = when {
        tzId.contains("Bangkok", ignoreCase = true) -> presetCities[0]
        tzId.contains("Tokyo", ignoreCase = true) -> presetCities[3]
        tzId.contains("Singapore", ignoreCase = true) -> presetCities[4]
        tzId.contains("Seoul", ignoreCase = true) -> presetCities[5]
        tzId.contains("London", ignoreCase = true) -> presetCities[6]
        tzId.contains("New_York", ignoreCase = true) -> presetCities[7]
        tzId.contains("Los_Angeles", ignoreCase = true) -> presetCities[8]
        else -> presetCities[0]
    }

    fun defaultForecast(): List<ForecastDay> {
        val cal = Calendar.getInstance()
        val fmt = SimpleDateFormat("EEE", Locale.US)
        val templates = listOf(
            Triple(2, 27, 22),
            Triple(0, 28, 23),
            Triple(61, 25, 21)
        )
        return templates.map { (code, hi, lo) ->
            cal.add(Calendar.DAY_OF_YEAR, 1)
            ForecastDay(fmt.format(cal.time).uppercase(Locale.US), code, hi, lo)
        }
    }

    fun aqiCategory(aqi: Int): Pair<String, Int> = when {
        aqi <= 50 -> "GOOD" to 0xFF4ADE80.toInt()
        aqi <= 100 -> "MODERATE" to 0xFFFACC15.toInt()
        aqi <= 150 -> "SENSITIVE" to 0xFFFB923C.toInt()
        aqi <= 200 -> "UNHEALTHY" to 0xFFF87171.toInt()
        aqi <= 300 -> "VERY POOR" to 0xFFC084FC.toInt()
        else -> "HAZARDOUS" to 0xFFEF4444.toInt()
    }

    fun weatherCondition(code: Int): String = when (code) {
        0 -> "Clear Sky"
        1 -> "Mostly Clear"
        2 -> "Partly Cloudy"
        3 -> "Overcast"
        45, 48 -> "Foggy"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67 -> "Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow Showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Partly Cloudy"
    }

    fun weatherIconKind(code: Int): WeatherIconKind = when (code) {
        0, 1 -> WeatherIconKind.Sun
        2 -> WeatherIconKind.PartlyCloudy
        3, 45, 48 -> WeatherIconKind.Cloudy
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> WeatherIconKind.Rain
        71, 73, 75, 77, 85, 86 -> WeatherIconKind.Snow
        95, 96, 99 -> WeatherIconKind.Storm
        else -> WeatherIconKind.PartlyCloudy
    }
}

internal object WallGadgetParser {
    data class WeatherSnapshot(
        val tempC: Int,
        val weatherCode: Int,
        val humidity: Int,
        val isDay: Boolean,
        val forecast: List<ForecastDay>
    )

    data class AirSnapshot(
        val aqi: Int,
        val pm25: Double,
        val pm10: Double
    )

    fun parseForecast(body: String): WeatherSnapshot {
        val root = JSONObject(body)
        val current = root.getJSONObject("current")
        val tempC = current.optDouble("temperature_2m", 26.0).roundToInt()
        val code = current.optInt("weather_code", 2)
        val humidity = current.optInt("relative_humidity_2m", 60)
        val isDay = current.optInt("is_day", 1) == 1
        val daily = root.optJSONObject("daily")
        val days = mutableListOf<ForecastDay>()
        if (daily != null) {
            val times = daily.optJSONArray("time") ?: JSONArray()
            val codes = daily.optJSONArray("weather_code") ?: JSONArray()
            val maxes = daily.optJSONArray("temperature_2m_max") ?: JSONArray()
            val mins = daily.optJSONArray("temperature_2m_min") ?: JSONArray()
            val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val out = SimpleDateFormat("EEE", Locale.US)
            // Skip index 0 (today) and take next 3 days for the 3-day forecast strip.
            val start = if (times.length() >= 4) 1 else 0
            for (i in start until minOf(times.length(), start + 3)) {
                val dateStr = times.optString(i, "")
                val label = runCatching {
                    iso.parse(dateStr)?.let { out.format(it).uppercase(Locale.US) }
                }.getOrNull() ?: "DAY"
                days.add(
                    ForecastDay(
                        dayLabel = label,
                        weatherCode = codes.optInt(i, code),
                        maxTempC = maxes.optDouble(i, tempC.toDouble()).roundToInt(),
                        minTempC = mins.optDouble(i, (tempC - 4).toDouble()).roundToInt()
                    )
                )
            }
        }
        return WeatherSnapshot(
            tempC = tempC,
            weatherCode = code,
            humidity = humidity,
            isDay = isDay,
            forecast = if (days.isNotEmpty()) days else WallGadgetDefaults.defaultForecast()
        )
    }

    fun parseAirQuality(body: String): AirSnapshot {
        val root = JSONObject(body)
        val current = root.getJSONObject("current")
        val aqi = current.optDouble("us_aqi", 32.0).roundToInt().coerceIn(0, 500)
        val pm25 = current.optDouble("pm2_5", 7.0).coerceAtLeast(0.0)
        val pm10 = current.optDouble("pm10", 14.0).coerceAtLeast(0.0)
        return AirSnapshot(aqi = aqi, pm25 = pm25, pm10 = pm10)
    }
}

internal object WallGadgetService {
    private const val TAG = "PuppyWallGadgets"

    private fun getText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 6_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "PuppyOS/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun refresh(current: WallGadgetData): WallGadgetData = withContext(Dispatchers.IO) {
        val lat = String.format(Locale.US, "%.4f", current.city.latitude)
        val lon = String.format(Locale.US, "%.4f", current.city.longitude)
        val weatherUrl =
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,relative_humidity_2m,is_day,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=4"
        val aqiUrl =
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
                "&current=us_aqi,pm2_5,pm10&timezone=auto"
        coroutineScope {
            val weatherJob = async { runCatching { WallGadgetParser.parseForecast(getText(weatherUrl)) } }
            val aqiJob = async { runCatching { WallGadgetParser.parseAirQuality(getText(aqiUrl)) } }
            val wRes = weatherJob.await()
            val aRes = aqiJob.await()
            val w = wRes.getOrNull()
            val a = aRes.getOrNull()
            if (w == null && a == null) {
                val err = wRes.exceptionOrNull()?.message ?: aRes.exceptionOrNull()?.message ?: "Offline"
                Log.w(TAG, "Wall gadget refresh failed: $err")
                return@coroutineScope current.copy(loading = false, error = "Offline (cached)")
            }
            current.copy(
                aqi = a?.aqi ?: current.aqi,
                pm25 = a?.pm25 ?: current.pm25,
                pm10 = a?.pm10 ?: current.pm10,
                tempC = w?.tempC ?: current.tempC,
                weatherCode = w?.weatherCode ?: current.weatherCode,
                humidity = w?.humidity ?: current.humidity,
                isDay = w?.isDay ?: current.isDay,
                forecast = w?.forecast ?: current.forecast,
                updatedAtMs = System.currentTimeMillis(),
                loading = false,
                error = null
            )
        }
    }
}

internal object WallGadgetStore {
    private const val PREFS = "wall_gadgets"

    fun load(context: Context): WallGadgetData {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fallbackCity = WallGadgetDefaults.defaultCity()
        val city = CitySpot(
            name = prefs.getString("city_name", fallbackCity.name) ?: fallbackCity.name,
            latitude = prefs.getFloat("city_lat", fallbackCity.latitude.toFloat()).toDouble(),
            longitude = prefs.getFloat("city_lon", fallbackCity.longitude.toFloat()).toDouble()
        )
        val forecastRaw = prefs.getString("forecast_json", null)
        val forecast = if (forecastRaw != null) {
            runCatching {
                val arr = JSONArray(forecastRaw)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    ForecastDay(
                        dayLabel = o.getString("d"),
                        weatherCode = o.getInt("c"),
                        maxTempC = o.getInt("hi"),
                        minTempC = o.getInt("lo")
                    )
                }.takeIf { it.isNotEmpty() }
            }.getOrNull() ?: WallGadgetDefaults.defaultForecast()
        } else WallGadgetDefaults.defaultForecast()
        return WallGadgetData(
            city = city,
            use24Hour = prefs.getBoolean("use_24h", false),
            aqi = prefs.getInt("aqi", 32),
            pm25 = prefs.getFloat("pm25", 7f).toDouble(),
            pm10 = prefs.getFloat("pm10", 14f).toDouble(),
            tempC = prefs.getInt("temp_c", 26),
            weatherCode = prefs.getInt("weather_code", 2),
            humidity = prefs.getInt("humidity", 62),
            isDay = prefs.getBoolean("is_day", true),
            forecast = forecast,
            updatedAtMs = prefs.getLong("updated_at", 0L)
        )
    }

    fun save(context: Context, data: WallGadgetData) {
        val arr = JSONArray()
        for (day in data.forecast) {
            arr.put(JSONObject().apply {
                put("d", day.dayLabel)
                put("c", day.weatherCode)
                put("hi", day.maxTempC)
                put("lo", day.minTempC)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("city_name", data.city.name)
            .putFloat("city_lat", data.city.latitude.toFloat())
            .putFloat("city_lon", data.city.longitude.toFloat())
            .putBoolean("use_24h", data.use24Hour)
            .putInt("aqi", data.aqi)
            .putFloat("pm25", data.pm25.toFloat())
            .putFloat("pm10", data.pm10.toFloat())
            .putInt("temp_c", data.tempC)
            .putInt("weather_code", data.weatherCode)
            .putInt("humidity", data.humidity)
            .putBoolean("is_day", data.isDay)
            .putString("forecast_json", arr.toString())
            .putLong("updated_at", data.updatedAtMs)
            .apply()
    }
}

/** Ray-plane hit testing for the 3 wall displays mounted above the TV on the -d wall. */
internal class WallDisplayHit(private val bounds: Bounds) {
    fun hit(camera: RoomCamera, x: Float, y: Float, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val eye = camera.eye.rotated(-Fetch.FRONT)
        val focal = height / (2 * camera.tanHalfFov)
        val ray = camera.toWorld(Point((x - width * .5) / focal, 1.0, (height * .5 - y) / focal))
            .rotated(-Fetch.FRONT) - eye
        if (eye.d <= bounds.high.d || ray.d >= 0) return false
        val t = (bounds.high.d - eye.d) / ray.d
        if (t <= 0) return false
        val p = eye + ray * t
        val pad = .24
        return p.x in (bounds.low.x - pad)..(bounds.high.x + pad) &&
            p.h in (bounds.low.h - pad)..(bounds.high.h + pad)
    }
}

private val GadgetCloseRed = Color(0xffd63b30)
private val GadgetTeal = Color(0xff1f7062)

@Composable
internal fun WallGadgetPanel(
    data: WallGadgetData,
    onRefresh: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    dismiss: () -> Unit
) {
    BackHandler(onBack = dismiss)
    val outside = remember { MutableInteractionSource() }
    val glass = Color(0xeefffaf2)
    val rim = BorderStroke(1.2.dp, Color.White.copy(alpha = .85f))
    val scale = remember { Animatable(.84f) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        scale.animateTo(1f, spring(dampingRatio = .72f, stiffness = Spring.StiffnessMediumLow))
    }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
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

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = .20f))
            .clickable(outside, indication = null, onClick = dismiss)
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .widthIn(max = 360.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    alpha = ((scale.value - .84f) / .16f).coerceIn(0f, 1f)
                }
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = glass,
                border = rim,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Header: City + live clock + refresh
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                data.city.name,
                                color = Ink,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "$clockStr · $dateStr",
                                color = Ink.copy(alpha = .66f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Surface(
                            onClick = onRefresh,
                            enabled = !data.loading,
                            shape = CircleShape,
                            color = Color(0xebe4f5f0),
                            border = BorderStroke(1.dp, GadgetTeal.copy(alpha = .38f))
                        ) {
                            Text(
                                if (data.loading) "Updating..." else "Refresh",
                                color = GadgetTeal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // AQI + Current Weather side-by-side equal-height summary tiles
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0xff14181e),
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        ) {
                            Column(
                                Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text("AIR QUALITY", color = Color(0xff9aa7b4), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${data.aqi}", color = aqiColor, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                    Text(aqiLabel, color = aqiColor, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(bottom = 5.dp), maxLines = 1)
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
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0xff14181e),
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        ) {
                            Column(
                                Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text("WEATHER", color = Color(0xff9aa7b4), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                Text("${data.tempC}°C", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "${WallGadgetDefaults.weatherCondition(data.weatherCode)} · ${data.humidity}%",
                                    color = Color(0xffcfd8e3),
                                    fontSize = 10.5.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // 3-Day Forecast row
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0x12312a23),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            for (day in data.forecast.take(3)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(day.dayLabel, color = Ink.copy(alpha = .62f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${day.maxTempC}° / ${day.minTempC}°", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        WallGadgetDefaults.weatherCondition(day.weatherCode),
                                        color = Ink.copy(alpha = .58f),
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    if (onOpenSettings != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Surface(
                                onClick = onOpenSettings,
                                shape = CircleShape,
                                color = Color.White.copy(alpha = .75f),
                                border = BorderStroke(1.dp, Ink.copy(alpha = .14f))
                            ) {
                                Text(
                                    "Display settings",
                                    color = Ink.copy(alpha = .78f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (data.error != null) {
                        Text(
                            data.error,
                            color = Color(0xffb85124),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Bottom close X circle
            Surface(
                onClick = dismiss,
                shape = CircleShape,
                color = Color(0xf0fdeceb),
                border = BorderStroke(1.6.dp, GadgetCloseRed.copy(alpha = .75f)),
                shadowElevation = 5.dp,
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = "Close wall display details" }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(16.dp)) {
                        val stroke = 2.5.dp.toPx()
                        drawLine(GadgetCloseRed, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
                        drawLine(GadgetCloseRed, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
                    }
                }
            }
        }
    }
}
