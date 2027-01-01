package dev.puppyos.home

import android.companion.CompanionDeviceService
import android.os.Build
import androidx.annotation.RequiresApi

/** Self-managed CompanionDeviceService backing the PuppyOS TV virtual display. */
@RequiresApi(Build.VERSION_CODES.S)
class TvCompanionService : CompanionDeviceService()
