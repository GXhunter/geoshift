package app.geoshift.data

import app.geoshift.core.Geo
import app.geoshift.core.LatLon
import app.geoshift.core.SimConfig

/** A receipt belongs to one fixed point, backend and simulation session only. */
internal data class PointConfirmation(val point: LatLon, val seed: Long, val backend: Backend) {
    fun current(r: Runtime, mode: Backend) = r.enabled && !r.routeMode && r.positionSet &&
        r.position == point && r.noiseSeed == seed && mode == backend

    fun moduleMatches(c: SimConfig?, sentAtMs: Long) = backend == Backend.XPOSED &&
        c != null && c.active && c.route == null && c.noiseSeed == seed &&
        c.writtenAt >= sentAtMs && c.position == point

    // GPS fixes include the configured drift and optional jitter. Reject stale or real fixes.
    fun gpsMatches(received: LatLon, mock: Boolean, fixNs: Long, sentNs: Long) = backend == Backend.MOCK &&
        mock && fixNs >= sentNs && received.valid && Geo.distance(point, received) <= 6.0
}
