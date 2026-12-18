/*
 * Copyright (c) 2026 Auxio Project
 * FavoritesCodecTest.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesCodecTest {
    @Test
    fun encodeAndDecode_roundTripsValidEntriesIncludingZeroTimestamp() {
        val original =
            linkedMapOf(
                "uid-a" to 0L,
                "uid-b" to 1_700_000_000_123L,
            )

        val encoded = FavoritesCodec.encode(original)
        val decoded = FavoritesCodec.decode(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun decode_returnsEmptyMapForNullBlankOrMalformedJson() {
        assertTrue(FavoritesCodec.decode(null).isEmpty())
        assertTrue(FavoritesCodec.decode("").isEmpty())
        assertTrue(FavoritesCodec.decode("   ").isEmpty())
        assertTrue(FavoritesCodec.decode("{bad").isEmpty())
        assertTrue(FavoritesCodec.decode("[1, 2]").isEmpty())
    }

    @Test
    fun decode_skipsBlankKeysAndNegativeOrNonNumericTimestamps() {
        val raw = """{"": 100, "  ": 200, "neg": -5, "badType": "abc", "valid": 42}"""

        val decoded = FavoritesCodec.decode(raw)

        assertEquals(mapOf("valid" to 42L), decoded)
    }
}
