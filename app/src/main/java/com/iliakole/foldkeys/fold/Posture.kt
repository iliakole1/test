package com.iliakole.foldkeys.fold

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/**
 * How the Fold is being held, reduced to what the layout cares about.
 * Hinge coordinates are in window pixels.
 *
 *  - [Tabletop]: half open, hinge horizontal. On the Fold 7 that is Flex mode
 *    with the phone turned landscape: bottom half flat on the table (keys),
 *    top half standing up (controls + the piano roll).
 *  - [Book]: half open, hinge vertical, held like a book.
 *  - [Flat]: fully open inner screen, the cover screen, or any normal phone.
 */
sealed interface Posture {
    data object Flat : Posture
    data class Tabletop(val hingeTop: Int, val hingeBottom: Int) : Posture
    data class Book(val hingeLeft: Int, val hingeRight: Int) : Posture
}

@Composable
fun rememberPosture(activity: Activity): Posture {
    var posture by remember { mutableStateOf<Posture>(Posture.Flat) }
    LaunchedEffect(activity) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
            val fold = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
            posture = when {
                fold == null || fold.state != FoldingFeature.State.HALF_OPENED -> Posture.Flat
                fold.orientation == FoldingFeature.Orientation.HORIZONTAL ->
                    Posture.Tabletop(fold.bounds.top, fold.bounds.bottom)
                else -> Posture.Book(fold.bounds.left, fold.bounds.right)
            }
        }
    }
    return posture
}
