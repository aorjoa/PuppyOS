package dev.puppyos.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

// The ball gets first pick. Only capture a pet if the finger landed on fur,
// leaving swipes on the room for orbit, the app drawer and quick settings.
internal fun Modifier.petGestures(
    scene: PuppyScene, onPet: () -> Unit, onHold: () -> Unit
) = pointerInput(scene) {
    awaitEachGesture {
        val down = awaitFirstDown(pass = PointerEventPass.Initial)
        val surface = scene.hitPuppySurface(down.position.x, down.position.y) ?: return@awaitEachGesture
        down.consume()
        var patted = false
        scene.pressHand(surface)
        scene.touch.press(surface.contact)
        try {
            var change = down
            val movedOrLifted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (change.pressed && (change.position - down.position).getDistance() < viewConfiguration.touchSlop) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                    if (change.isConsumed || event.changes.size > 1) return@withTimeoutOrNull false
                    change.consume()
                    scene.hitPuppySurface(change.position.x, change.position.y)?.let(scene::strokeHand)
                }
                true
            }
            if (movedOrLifted == false) return@awaitEachGesture
            if (movedOrLifted == null) {
                onHold()
                return@awaitEachGesture
            }
            // Credit joy exactly once per gesture, independent of sampling rate.
            onPet()
            if (!change.pressed) {
                patted = true
                scene.patHand()
                scene.touch.pat()
                return@awaitEachGesture
            }
            while (change.pressed) {
                val p = change.position
                val hit = scene.hitPuppySurface(p.x, p.y)
                scene.touch.stroke(hit?.contact)
                scene.strokeHand(hit)
                val event = awaitPointerEvent(PointerEventPass.Initial)
                change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed || event.changes.size > 1) break
                change.consume()
            }
        } finally {
            if (!patted) scene.releaseHand()
            scene.touch.release()
        }
    }
}
