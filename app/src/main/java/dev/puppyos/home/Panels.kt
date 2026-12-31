package dev.puppyos.home

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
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
    Box(Modifier.fillMaxSize().clickable(outside, indication = null, onClick = dismiss)
        .safeDrawingPadding().padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
        Surface(
            shape = RoundedCornerShape(30.dp), shadowElevation = 6.dp, color = Cream,
            modifier = Modifier.padding(top = 14.dp).widthIn(max = 430.dp).fillMaxWidth()
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp, 10.dp, 12.dp, 18.dp)) {
                Row(Modifier.padding(start = 12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (resting) "Napping" else "Puppy care", color = Ink,
                        fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Close(dismiss)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Need(Care.Feed, "Fullness", puppy.fullness, Color(0xffb04e23), apply)
                    Need(Care.Play, "Joy", puppy.joy, Color(0xff277264), apply)
                    Need(if (resting) Care.Wake else Care.Sleep, "Energy", puppy.energy, Color(0xff435d96), apply)
                }
                Row(Modifier.fillMaxWidth().padding(top=10.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for (action in listOf(if (sitting) "Stand" else "Sit", "Run", "Bark")) {
                        FilledTonalButton(onClick={ onTrick(action) }, enabled=!resting,
                            modifier=Modifier.weight(1f), contentPadding=PaddingValues(6.dp)) {
                            Text(action)
                        }
                    }
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                        Text("Sound", color=Ink,fontSize=12.sp)
                        Switch(checked=sound, onCheckedChange=onSound,
                            modifier=Modifier.semantics { contentDescription="Bark sound" })
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Need(action: Care, label: String, value: Float, tint: Color, apply: (Care) -> Unit) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(21.dp)).background(tint.copy(alpha = .09f))
        .clickable(role = Role.Button) { apply(action) }.padding(vertical = 15.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(38.dp)) {
            val w = size.width
            val pale = Color.White
            when (action) {
                Care.Feed -> {
                    for (i in 0..3) drawCircle(tint.copy(alpha=.76f), w*.105f,
                        Offset(w*(.26f+.16f*i),w*(if (i in 1..2) .34f else .42f)))
                    drawRoundRect(tint, Offset(.09f*w,.48f*w), Size(.82f*w,.34f*w), CornerRadius(w*.11f))
                    drawRoundRect(pale, Offset(.35f*w,.622f*w), Size(.30f*w,.055f*w), CornerRadius(.04f*w))
                }
                Care.Play -> {
                    drawCircle(tint, .425f*w)
                    for (dx in listOf(-.43f,.57f)) {
                        drawArc(pale,if(dx<0) -45f else 135f,90f,false,
                            Offset(dx*w,.07f*w), Size(w*.86f,w*.86f),style=Stroke(w*.06f))
                    }
                }
                Care.Wake -> {
                    drawCircle(tint,.26f*w)
                    for (i in 0..7) {
                        val a = i*Math.PI/4
                        val dir = Offset(kotlin.math.cos(a).toFloat(),kotlin.math.sin(a).toFloat())
                        drawLine(tint,center+dir*(.36f*w),center+dir*(.45f*w), .068f*w, StrokeCap.Round)
                    }
                }
                Care.Sleep -> {
                    val outer = Path().apply { addOval(Rect(center, w*.415f)) }
                    val inner = Path().apply { addOval(Rect(Offset(.675f*w,.318f*w), w*.356f)) }
                    drawPath(Path.combine(PathOperation.Difference, outer, inner), tint)
                    drawCircle(tint,.061f*w,Offset(.67f*w,.28f*w))
                }
                else -> Unit
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(action.name, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth(.74f).height(5.dp).clip(CircleShape).background(tint.copy(alpha=.17f))) {
            Box(Modifier.fillMaxWidth(value).fillMaxHeight().background(tint))
        }
        Spacer(Modifier.height(5.dp))
        Text("$label ${(100*value).roundToInt()}%", color = Ink.copy(alpha=.78f), fontSize = 11.sp)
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
