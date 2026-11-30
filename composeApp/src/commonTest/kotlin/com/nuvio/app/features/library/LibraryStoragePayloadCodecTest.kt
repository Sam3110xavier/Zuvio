package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryStoragePayloadCodecTest {
    @Test
    fun `legacy payload defaults native status to plan to watch`() {
        val payload = """{"items":[{"id":"movie-1","type":"movie","name":"Movie","savedAtEpochMs":1}]}"""

        val decoded = LibraryStoragePayloadCodec.decode(payload)

        assertEquals(NativeLibraryStatus.PLAN_TO_WATCH, decoded.items.single().nativeStatus)
    }

    @Test
    fun `dropped and on hold statuses survive local storage`() {
        for (status in listOf(NativeLibraryStatus.DROPPED, NativeLibraryStatus.ON_HOLD)) {
            val state = LibraryLocalState()
            val token = state.beginProfileLoad(profileId = 1).snapshot.token
            state.completeProfileLoad(
                token = token,
                activeProfileId = 1,
                items = listOf(
                    LibraryItem(
                        id = "movie-1",
                        type = "movie",
                        name = "Movie",
                        savedAtEpochMs = 1L,
                        nativeStatus = status,
                    ),
                ),
            )

            val decoded = LibraryStoragePayloadCodec.decode(
                LibraryStoragePayloadCodec.encode(state.snapshot()),
            )

            assertEquals(status, decoded.items.single().nativeStatus)
        }
    }

    @Test
    fun `native status update does not change the saved timestamp`() {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = listOf(
                LibraryItem(
                    id = "movie-1",
                    type = "movie",
                    name = "Movie",
                    savedAtEpochMs = 123L,
                ),
            ),
        )

        val updated = state.upsert(
            state.find("movie-1", "movie")!!.copy(nativeStatus = NativeLibraryStatus.DROPPED),
        )

        assertEquals(123L, updated.items.single().savedAtEpochMs)
        assertEquals(NativeLibraryStatus.DROPPED, updated.items.single().nativeStatus)
    }
}
