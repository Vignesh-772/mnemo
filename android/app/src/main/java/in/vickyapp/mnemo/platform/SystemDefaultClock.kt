package `in`.vickyapp.mnemo.platform

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * `Clock.systemDefaultZone()` pins the zone when it is created, so a time-zone change while the
 * process lives would leave "today" in the old zone. This one asks the system every time.
 */
object SystemDefaultClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = system(zone)

    override fun instant(): Instant = Instant.now()
}
