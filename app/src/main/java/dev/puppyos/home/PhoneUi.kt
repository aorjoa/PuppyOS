@file:Suppress("DEPRECATION")
package dev.puppyos.home

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.PhoneAccountHandle
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val Green = Color(0xff13825c)
private val Red = Color(0xffcc3945)
private val Brown = Color(0xff814728)
private val Soft = Color(0xfff6e8db)

@Composable
internal fun PhoneBackdrop(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
        Color(0xffffede0),Color(0xfffffaf5),Color(0xfff9e8d9))))) {
        for ((x,y,deg) in listOf(Triple(.12f,.1f,-23f),Triple(.82f,.21f,20f),
            Triple(.18f,.83f,-22f),Triple(.89f,.72f,15f))) {
            Box(Modifier.fillMaxWidth(x).fillMaxHeight(y), contentAlignment = Alignment.BottomEnd) {
                Icon(painterResource(R.drawable.ic_paw),null,Modifier.size(40.dp).rotate(deg),Brown.copy(.12f))
            }
        }
        Box(Modifier.fillMaxSize(),content=content)
    }
}

@Composable
private fun PuppyCard(showDog: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.widthIn(max=418.dp).fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        if (showDog) Image(painterResource(R.drawable.settings_puppy),null,Modifier.width(178.dp).height(73.dp))
        Column(Modifier.offset(y=(-2).dp).shadow(8.dp,RoundedCornerShape(32.dp))
            .background(Cream).padding(horizontal=18.dp,vertical=19.dp).fillMaxWidth(),
            horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}

@Composable
internal fun BoxScope.CallPanel(line: PhoneLine, scene: PuppyScene? = null, showKeypad: Boolean = false) {
    if (line.ringing) {
        key(line.call) { IncomingScreen(line.caller, line.status, scene, line::respond) }
        return
    }
    val inRoom = scene != null
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var keypad by remember(line.call,showKeypad) { mutableStateOf(showKeypad) }
    val call = line.call
    val wide = LocalWindowInfo.current.containerSize.width >= with(LocalDensity.current) { 800.dp.toPx() }
    Box(Modifier.fillMaxSize().then(if (inRoom)
        Modifier.background(Brush.verticalGradient(listOf(Color.Transparent,Color(0x16000000),
            Color(0x553f2215)))) else Modifier).safeDrawingPadding()
        .verticalScroll(scroll).padding(16.dp),
        contentAlignment=when {
            !inRoom -> Alignment.Center
            wide -> Alignment.CenterStart
            else -> Alignment.BottomCenter
        }) {
        PuppyCard(showDog = !inRoom) {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(line.state) {
                while (line.state == Call.STATE_ACTIVE) {
                    now=System.currentTimeMillis()
                    delay(1000)
                }
            }
            val elapsed = ((now-line.connected)/1000).coerceAtLeast(0)
            val title = if (line.state == Call.STATE_ACTIVE && line.connected>0)
                String.format(Locale.ROOT,"Connected  ·  %02d:%02d",elapsed/60,elapsed%60) else line.status
            Text(title,color=Brown,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            Text(line.caller,fontSize=if (line.caller.length>15) 21.sp else 28.sp,color=Ink,
                fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
            if (line.state == Call.STATE_SELECT_PHONE_ACCOUNT) {
                val accounts = call.details.intentExtras
                    ?.getParcelableArrayList<PhoneAccountHandle>("android.telecom.extra.PHONE_ACCOUNT_HANDLES")
                accounts?.forEachIndexed { index, handle ->
                    TextButton(onClick={ call.phoneAccountSelected(handle,false) }) { Text("SIM ${index+1}") }
                }
            }
            val audio = Calls.audio
            val speaker = audio?.route == CallAudioState.ROUTE_SPEAKER
            val muted = audio?.isMuted == true
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                TextButton(onClick={ Calls.service?.setMuted(!muted) }) {
                    Text(if (muted) "Unmute" else "Mute")
                }
                TextButton(onClick={ keypad=!keypad }) { Text(if (keypad) "Hide" else "Keypad") }
                TextButton(onClick={ Calls.service?.setAudioRoute(
                    if (speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER) }) {
                    Text(if (speaker) "Earpiece" else "Speaker")
                }
            }
            if (keypad) NumberPad(allowPlus=false) { digit ->
                call.playDtmfTone(digit)
                scope.launch { delay(130); call.stopDtmfTone() }
            }
            Calls.lines.drop(1).forEach { other ->
                TextButton(onClick={ other.call.unhold() }) { Text("Resume ${other.caller}") }
            }
            if (line.state == Call.STATE_HOLDING) {
                TextButton(onClick={ call.unhold() }) { Text("Resume") }
            }
            Button(onClick={ call.disconnect() },colors=ButtonDefaults.buttonColors(containerColor=Red),
                modifier=Modifier.fillMaxWidth().height(56.dp)) {
                Icon(painterResource(R.drawable.handset),null,Modifier.rotate(135f))
                Spacer(Modifier.width(12.dp))
                Text("End call",fontSize=17.sp)
            }
        }
    }
}

@Composable
private fun NumberPad(allowPlus: Boolean = true, onKey: (Char) -> Unit) {
    val letters = listOf("","ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ","","+","")
    for (row in 0..3) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            for (col in 0..2) {
                val i=row*3+col
                val digit="123456789*0#"[i]
                Box(Modifier.weight(1f).height(59.dp).clip(RoundedCornerShape(21.dp)).background(Soft)
                    .combinedClickable(onClick={ onKey(digit) },
                        onLongClick=if (allowPlus && digit=='0') ({ onKey('+') }) else null),
                    contentAlignment=Alignment.Center) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(digit.toString(),fontSize=25.sp,lineHeight=27.sp,fontWeight=FontWeight.Medium,color=Ink)
                        if (letters[i].isNotEmpty() && (allowPlus || digit!='0')) Text(letters[i],fontSize=10.sp,lineHeight=12.sp,
                            letterSpacing=1.6.sp,fontWeight=FontWeight.SemiBold,color=Brown)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DialPad(number: String, edit: ((String)->String)->Unit, call: ()->Unit, close: ()->Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        contentAlignment=Alignment.Center) {
        PuppyCard {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_paw),null,Modifier.size(29.dp),Brown)
                Text("Puppy phone",Modifier.padding(start=10.dp).weight(1f),color=Ink,
                    fontSize=23.sp,fontWeight=FontWeight.Bold)
                Close(close)
            }
            Row(Modifier.fillMaxWidth().heightIn(min=57.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(number.ifEmpty { "Enter a number" },Modifier.weight(1f),color=if(number.isEmpty()) Brown else Ink,
                    fontSize=if(number.isEmpty() || number.length>14) 20.sp else 29.sp,
                    fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
                if (number.isNotEmpty()) Box(Modifier.size(48.dp).clip(CircleShape)
                    .combinedClickable(onClick={ edit { it.dropLast(1) } },onLongClick={ edit { "" } })
                    .semantics { contentDescription="Delete digit" },contentAlignment=Alignment.Center) {
                    Text("⌫",color=Brown,fontSize=24.sp)
                }
            }
            NumberPad { digit ->
                edit { if (it.length<32 && (digit!='+' || it.isEmpty())) it+digit else it }
            }
            Button(onClick=call, enabled=number.any { it.isDigit() },
                colors=ButtonDefaults.buttonColors(containerColor=Green,disabledContainerColor=Green.copy(.48f),
                    disabledContentColor=Color.White),modifier=Modifier.fillMaxWidth().height(58.dp)) {
                Icon(painterResource(R.drawable.handset),null)
                Spacer(Modifier.width(10.dp))
                Text("Call",fontSize=19.sp,fontWeight=FontWeight.Bold)
            }
        }
    }
}
