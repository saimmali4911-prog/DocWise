package pk.docwise.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberMarkerState

@Composable
fun DoctorsMap() {
    val nav = LocalNav.current
    val docs = Args.mapDoctors
    val me = Args.mapPos?.let { LatLng(it.first, it.second) }
    val pts = docs.mapNotNull { d ->
        val la = d["lat"].d; val ln = d["lng"].d
        if (la != null && ln != null) d to LatLng(la, ln) else null
    }
    val start = me ?: pts.firstOrNull()?.second ?: LatLng(31.5204, 74.3587) // Lahore centre
    val cam = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(start, 11f) }
    Box(Modifier.fillMaxSize()) {
        GoogleMap(
            Modifier.fillMaxSize(), cameraPositionState = cam,
            properties = MapProperties(isMyLocationEnabled = me != null),
            onMapLoaded = {
                val all = pts.map { it.second } + listOfNotNull(me)
                if (all.size > 1) {
                    val b = LatLngBounds.builder(); all.forEach { b.include(it) }
                    runCatching { cam.move(CameraUpdateFactory.newLatLngBounds(b.build(), 120)) }
                }
            },
        ) {
            pts.forEach { (d, ll) ->
                Marker(
                    state = rememberMarkerState(key = d["id"].s, position = ll),
                    title = d["user"]["name"].s,
                    snippet = "${d["specialty"]["name"].s} · Rs ${d["fee"].s}${if (d["distanceKm"].has) " · ${d["distanceKm"].s} km" else ""}",
                    onInfoWindowClick = { nav.navigate("doctor/${d["id"].s}") },
                )
            }
        }
        Box(Modifier.align(Alignment.TopCenter).padding(12.dp).clip(RoundedCornerShape(16.dp)).background(C.card).padding(horizontal = 12.dp, vertical = 6.dp)) {
            T(if (docs.isNotEmpty()) "Tap a pin, then its label, to open the profile" else "No doctors to show", size = 13)
        }
    }
}
