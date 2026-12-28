package com.devbangs.orbit

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight

/** Takes a video that no longer exists off every screen that shows it. */
internal fun OrbitState.forgetVideo(id: String) {
    fun List<FeedPost>.without() = filter { it.id != id }
    posts = posts.without()
    yourOrbitPosts = yourOrbitPosts.without()
    friendsPosts = friendsPosts.without()
    nearbyPosts = nearbyPosts.without()
    profilePlayerPosts = profilePlayerPosts.without()
    if (commentsFor?.id == id) commentsFor = null
}

/** Deletes one of this person's own videos. It leaves the screens only once the server has let go of it. */
internal suspend fun deleteVideo(context: Context, state: OrbitState, id: String) {
    val problem = TrustApi.deleteVideo(context, id)
    if (problem != null) return Notice.show(problem)
    state.forgetVideo(id)
    Notice.show("Video deleted")
    state.reload()
}

/** The one thing on a video that can't be taken back, so it says what goes and what to do instead. */
@Composable
internal fun DeleteVideoDialog(hidden: Boolean, onDelete: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep, containerColor = OrbitVoid,
        title = { Text("Delete this video?", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "It goes for good, with its likes and comments. Nobody can bring it back." + if (hidden) "" else " To keep it for yourself, choose Remove from public instead.",
                color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.body
            )
        },
        confirmButton = { TextButton(onClick = onDelete) { Text("Delete", color = OrbitClay, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onKeep) { Text("Keep it", color = OrbitBone, fontWeight = FontWeight.Bold) } }
    )
}
