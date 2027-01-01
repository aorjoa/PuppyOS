package dev.puppyos.home

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import kotlin.math.roundToInt

internal val Cream = Color(0xfffffaf1)
internal val Ink = Color(0xff312a23)

@Composable
internal fun Close(dismiss: () -> Unit) {
    IconButton(onClick = dismiss, modifier = Modifier.semantics { contentDescription = "Close" }) {
        Canvas(Modifier.size(16.dp)) {
            drawLine(Ink, Offset.Zero, Offset(size.width,size.height), 1.8.dp.toPx(), StrokeCap.Round)
            drawLine(Ink, Offset(size.width,0f), Offset(0f,size.height), 1.8.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
fun CarePanel(puppy: Puppy, resting: Boolean, sitting: Boolean, apply: (Care) -> Unit, sound: Boolean,
              onSound: (Boolean) -> Unit, onTrick: (String) -> Unit, dismiss: () -> Unit) {
    val outside = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val glass = Color(0xdcfffaf2)
    val rim = BorderStroke(1.dp, Color.White.copy(alpha = .78f))
    val scales = remember { List(4) { Animatable(.74f) } }
    LaunchedEffect(Unit) {
        scales.forEachIndexed { index, anim ->
            launch {
                delay(index * 36L)
                anim.animateTo(1f, spring(dampingRatio = .68f, stiffness = Spring.StiffnessMediumLow))
            }
        }
    }
    Box(
        Modifier.fillMaxSize().clickable(outside, indication = null, onClick = dismiss)
            .safeDrawingPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier.widthIn(max = 390.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: optional "Napping" pill centered/left + floating circular X at upper right.
            Box(Modifier.fillMaxWidth().height(38.dp)) {
                if (resting) {
                    Surface(
                        shape = CircleShape,
                        color = glass,
                        border = rim,
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Text(
                            "Napping",
                            color = Color(0xff3d568f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
                Surface(
                    onClick = dismiss,
                    shape = CircleShape,
                    color = glass,
                    border = rim,
                    modifier = Modifier.align(Alignment.CenterEnd).size(38.dp)
                        .semantics { contentDescription = "Close" }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(13.dp)) {
                            drawLine(Ink.copy(alpha = .84f), Offset.Zero, Offset(size.width, size.height), 1.9.dp.toPx(), StrokeCap.Round)
                            drawLine(Ink.copy(alpha = .84f), Offset(size.width, 0f), Offset(0f, size.height), 1.9.dp.toPx(), StrokeCap.Round)
                        }
                    }
                }
            }

            // Three large circular primary actions arranged in a gentle upward arc (center elevated).
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Top
            ) {
                CircularNeed(
                    action = Care.Feed,
                    label = "Fullness",
                    value = puppy.fullness,
                    tint = Color(0xffb85124),
                    glass = glass,
                    rim = rim,
                    apply = apply,
                    modifier = Modifier.padding(top = 24.dp).graphicsLayer {
                        val s = scales[0].value; scaleX = s; scaleY = s; alpha = ((s - .74f) / .26f).coerceIn(0f, 1f)
                    }
                )
                CircularNeed(
                    action = Care.Play,
                    label = "Joy",
                    value = puppy.joy,
                    tint = Color(0xff1f7062),
                    glass = glass,
                    rim = rim,
                    apply = apply,
                    modifier = Modifier.graphicsLayer {
                        val s = scales[1].value; scaleX = s; scaleY = s; alpha = ((s - .74f) / .26f).coerceIn(0f, 1f)
                    }
                )
                CircularNeed(
                    action = if (resting) Care.Wake else Care.Sleep,
                    label = "Energy",
                    value = puppy.energy,
                    tint = Color(0xff3d568f),
                    glass = glass,
                    rim = rim,
                    apply = apply,
                    modifier = Modifier.padding(top = 24.dp).graphicsLayer {
                        val s = scales[2].value; scaleX = s; scaleY = s; alpha = ((s - .74f) / .26f).coerceIn(0f, 1f)
                    }
                )
            }

            Spacer(Modifier.height(14.dp))

            // Secondary circular mini-actions (Sit/Stand, Run, Bark, Sound) tucked neatly below the arc.
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.graphicsLayer {
                    val s = scales[3].value; scaleX = s; scaleY = s; alpha = ((s - .74f) / .26f).coerceIn(0f, 1f)
                }
            ) {
                for (action in listOf(if (sitting) "Stand" else "Sit", "Run", "Bark")) {
                    Surface(
                        onClick = { onTrick(action) },
                        enabled = !resting,
                        shape = CircleShape,
                        color = if (resting) glass.copy(alpha = .50f) else glass,
                        border = rim,
                        modifier = Modifier.size(50.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                action,
                                color = if (resting) Ink.copy(alpha = .36f) else Ink,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
                SoundCircle(sound, glass, rim, onSound)
            }
        }
    }
}

@Composable
private fun SoundCircle(enabled: Boolean, glass: Color, rim: BorderStroke, onToggle: (Boolean) -> Unit) {
    val activeTint = Color(0xff1b6b61)
    Surface(
        onClick = { onToggle(!enabled) },
        shape = CircleShape,
        color = if (enabled) Color(0xe2e8f6f2) else glass,
        border = if (enabled) BorderStroke(1.dp, activeTint.copy(alpha = .35f)) else rim,
        modifier = Modifier.size(50.dp).semantics {
            contentDescription = "Puppy sounds"
            role = Role.Switch
            stateDescription = if (enabled) "On" else "Off"
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(19.dp)) {
                val w = size.width
                val h = size.height
                val color = if (enabled) activeTint else Ink.copy(alpha = .48f)
                val body = Path().apply {
                    moveTo(w * .14f, h * .38f)
                    lineTo(w * .34f, h * .38f)
                    lineTo(w * .56f, h * .20f)
                    lineTo(w * .56f, h * .80f)
                    lineTo(w * .34f, h * .62f)
                    lineTo(w * .14f, h * .62f)
                    close()
                }
                drawPath(body, color)
                val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
                if (enabled) {
                    drawArc(color, -42f, 84f, false, Offset(w * .48f, h * .28f), Size(w * .26f, h * .44f), style = stroke)
                    drawArc(color, -48f, 96f, false, Offset(w * .52f, h * .15f), Size(w * .40f, h * .70f), style = stroke)
                } else {
                    drawLine(color, Offset(w * .68f, h * .34f), Offset(w * .90f, h * .66f), 1.6.dp.toPx(), StrokeCap.Round)
                    drawLine(color, Offset(w * .90f, h * .34f), Offset(w * .68f, h * .66f), 1.6.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun CircularNeed(
    action: Care,
    label: String,
    value: Float,
    tint: Color,
    glass: Color,
    rim: BorderStroke,
    apply: (Care) -> Unit,
    modifier: Modifier = Modifier
) {
    val pct = (100 * value).roundToInt()
    Surface(
        onClick = { apply(action) },
        shape = CircleShape,
        color = glass,
        border = rim,
        modifier = modifier.size(94.dp).semantics(mergeDescendants = true) {
            contentDescription = "${action.name}, $label $pct percent"
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Radial progress ring hugging the inner circumference of the circle.
            Canvas(Modifier.fillMaxSize().padding(4.5.dp)) {
                val ringWidth = 3.5.dp.toPx()
                val inset = ringWidth / 2f
                val arcSize = Size(size.width - ringWidth, size.height - ringWidth)
                val topLeft = Offset(inset, inset)
                val stroke = Stroke(ringWidth, cap = StrokeCap.Round)
                drawArc(tint.copy(alpha = .15f), 0f, 360f, false, topLeft, arcSize, style = stroke)
                val sweep = 360f * value.coerceIn(0f, 1f)
                if (sweep > 1f) {
                    drawArc(tint, -90f, sweep, false, topLeft, arcSize, style = stroke)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(25.dp)) {
                    val w = size.width
                    val pale = Color.White
                    when (action) {
                        Care.Feed -> {
                            for (i in 0..3) drawCircle(tint.copy(alpha = .76f), w * .105f,
                                Offset(w * (.26f + .16f * i), w * (if (i in 1..2) .34f else .42f)))
                            drawRoundRect(tint, Offset(.09f * w, .48f * w), Size(.82f * w, .34f * w), CornerRadius(w * .11f))
                            drawRoundRect(pale, Offset(.35f * w, .622f * w), Size(.30f * w, .055f * w), CornerRadius(.04f * w))
                        }
                        Care.Play -> {
                            drawCircle(tint, .425f * w)
                            for (dx in listOf(-.43f, .57f)) {
                                drawArc(pale, if (dx < 0) -45f else 135f, 90f, false,
                                    Offset(dx * w, .07f * w), Size(w * .86f, w * .86f), style = Stroke(w * .075f))
                            }
                        }
                        Care.Wake -> {
                            drawCircle(tint, .26f * w)
                            for (i in 0..7) {
                                val a = i * Math.PI / 4
                                val dir = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
                                drawLine(tint, center + dir * (.36f * w), center + dir * (.45f * w), .075f * w, StrokeCap.Round)
                            }
                        }
                        Care.Sleep -> {
                            val outer = Path().apply { addOval(Rect(center, w * .415f)) }
                            val inner = Path().apply { addOval(Rect(Offset(.675f * w, .318f * w), w * .356f)) }
                            drawPath(Path.combine(PathOperation.Difference, outer, inner), tint)
                            drawCircle(tint, .065f * w, Offset(.67f * w, .28f * w))
                        }
                        else -> Unit
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(action.name, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                Text("$pct%", color = Ink.copy(alpha = .66f), fontSize = 10.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private data class Entry(val name: String, val component: ComponentName, val icon: ImageBitmap)

@Composable
fun AppDrawer(open: (Intent) -> Unit, watch: () -> Unit, dismiss: () -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<Entry>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .filter {
                    val info = it.activityInfo
                    info.exported && (info.packageName != context.packageName ||
                        info.name == PhoneActivity::class.java.name ||
                        (systemEdition && info.name == "${context.packageName}.PuppySettings"))
                }
                .mapNotNull {
                    try {
                        Entry(it.loadLabel(pm).toString(),
                            ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                            it.loadIcon(pm).toBitmap(128,128).asImageBitmap())
                    } catch (_: android.content.res.Resources.NotFoundException) { null }
                }
                .distinctBy { it.component }
                .sortedWith(compareBy(Collator.getInstance()) { it.name })
        }
    }
    Surface(color = Cream, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 12.dp)) {
            Column(Modifier.pointerInput(Unit) {
                var drag = 0f
                detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
                    if (drag > 40.dp.toPx()) dismiss()
                }) { _, dy -> drag += dy }
            }) {
                Box(Modifier.padding(top = 10.dp).align(Alignment.CenterHorizontally)
                    .size(38.dp,4.dp).clip(CircleShape).background(Ink.copy(.18f)))
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 10.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Apps", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        open(if (systemEdition) Intent(PUPPY_SETTINGS).setPackage(context.packageName)
                             else Intent(Settings.ACTION_SETTINGS))
                    }) { Text("Settings") }
                    TextButton(onClick = { open(Intent(Settings.ACTION_HOME_SETTINGS)) }) { Text("Home app") }
                    Close(dismiss)
                }
            }
            if (apps?.none { it.component.packageName == YouTubeSite.appPackage } == true) {
                FilledTonalButton(onClick = watch, modifier = Modifier.fillMaxWidth()) {
                    Text("YouTube")
                }
            }
            if (apps == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            LazyVerticalGrid(columns = GridCells.Adaptive(82.dp)) {
                items(apps.orEmpty(), key = { it.component.flattenToString() }) { app ->
                    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) {
                        if (app.component.packageName == YouTubeSite.appPackage) watch()
                        else open(Intent.makeMainActivity(app.component)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                    }.padding(4.dp, 13.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(bitmap = app.icon, contentDescription = null, modifier = Modifier.size(51.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(app.name, color = Ink, fontSize = 12.sp, overflow = TextOverflow.Ellipsis, maxLines = 1)
                    }
                }
            }
        }
    }
}
