package com.gracie.island.swe

import com.gracie.island.events.BatteryStatus
import com.gracie.island.events.CellStatus
import com.gracie.island.events.WifiStatus
import com.gracie.island.service.UnreadCounts

/**
 * The live values every resting-pill widget reads from. A new data source (weather, ...) is added
 * here once, not to each widget. [battery], [wifi] and [cell] are null while no reading is available.
 */
data class SweData(
    val counts: UnreadCounts,
    val battery: BatteryStatus?,
    val wifi: WifiStatus?,
    val cell: CellStatus?,
)
