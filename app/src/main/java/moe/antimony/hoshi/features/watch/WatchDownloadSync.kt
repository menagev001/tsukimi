package moe.antimony.hoshi.features.watch

import android.util.Log
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import moe.antimony.hoshi.di.IoDispatcher
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.PlaybackStopInfo

/** Tells Jellyfin where offline playback stopped, once the server can be reached again. */
@Singleton
class WatchDownloadSync @Inject constructor(
    private val store: WatchDownloadStore,
    private val jellyfinRepository: JellyfinRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    /** Sends the saved positions of downloaded videos; stops at the first failure, e.g. while offline. */
    suspend fun syncPositions() = withContext(ioDispatcher) {
        val pending = store.records.value.values.filter { it.hasUnsyncedPosition }
        if (pending.isEmpty()) return@withContext
        val api = try {
            jellyfinRepository.session().api
        } catch (error: JellyfinNotSignedInException) {
            return@withContext
        }
        for (record in pending) {
            try {
                api.sessionApi.reportPlaybackStopped(
                    PlaybackStopInfo(
                        itemId = UUID.fromString(record.itemId),
                        mediaSourceId = record.mediaSourceId,
                        playSessionId = null,
                        positionTicks = record.positionMs.msToTicks(),
                        failed = false,
                    ),
                )
                // Playback may have moved on while the report was sent; only clear what was sent.
                store.update(record.itemId) {
                    if (it.positionMs == record.positionMs) it.copy(hasUnsyncedPosition = false) else it
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(Tag, "Could not send the offline position: ${error.message}")
                return@withContext
            }
        }
    }

    private companion object {
        const val Tag = "WatchDownloadSync"
    }
}
