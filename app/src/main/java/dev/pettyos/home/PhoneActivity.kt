package dev.pettyos.home

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color

class PhoneActivity : ComponentActivity() {
    private var digits by mutableStateOf("")
    private val roles by lazy { getSystemService(RoleManager::class.java) }
    private val requestDialer = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (!roles.isRoleHeld(RoleManager.ROLE_DIALER)) {
            Toast.makeText(this, "Choose PettyOS as your phone app to use the paw slider.", Toast.LENGTH_LONG).show()
        }
    }
    private val requestCall = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(this, "Call permission is off.", Toast.LENGTH_SHORT).show()
    }

    private fun number(intent: Intent): String {
        val data=intent.data
        return if (intent.action == Intent.ACTION_DIAL && data?.scheme == "tel")
            data.schemeSpecificPart.orEmpty().filter { it in "0123456789*#+" }.take(32) else ""
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        digits = number(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("digits",digits)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        digits = savedInstanceState?.getString("digits") ?: number(intent)
        if (savedInstanceState == null && roles.isRoleAvailable(RoleManager.ROLE_DIALER)
            && !roles.isRoleHeld(RoleManager.ROLE_DIALER)) {
            requestDialer.launch(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER))
        }
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xff207460))) {
                PhoneBackdrop {
                    var hadCall by rememberSaveable { mutableStateOf(false) }
                    val line = Calls.line
                    LaunchedEffect(line != null) {
                        if (line != null) hadCall=true else if (hadCall) finish()
                    }
                    if (line == null) DialPad(digits,{ digits=it(digits) },::place,::finish)
                    else CallPanel(line)
                }
            }
        }
    }

    private fun place() {
        if (Calls.line != null || digits.none { it.isDigit() }) return
        val address=Uri.fromParts("tel",digits,null)
        if (!roles.isRoleHeld(RoleManager.ROLE_DIALER)) {
            startActivity(Intent(Intent.ACTION_DIAL,address))
            return
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestCall.launch(Manifest.permission.CALL_PHONE)
            return
        }
        try {
            getSystemService(TelecomManager::class.java).placeCall(address, Bundle())
        } catch (_: SecurityException) {
            Toast.makeText(this,"Android blocked the call.",Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() { super.onResume(); Calls.phoneVisible=true }
    override fun onPause() { Calls.phoneVisible=false; super.onPause() }
}

// Only Telecom's current call can be displayed on top of the lock screen.
class CallActivity : ComponentActivity() {
    private var keypad by mutableStateOf(false)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        keypad = intent.getBooleanExtra("keypad",false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keypad = intent.getBooleanExtra("keypad",false)
        enableEdgeToEdge()
        setContent {
            val line = Calls.line
            if (line == null) LaunchedEffect(Unit) { finish() }
            else MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xff207460))) {
                PhoneBackdrop { CallPanel(line,showKeypad=keypad) }
            }
        }
    }
}
