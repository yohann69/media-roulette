package com.yohann69.mediaroulette

import com.yohann69.mediaroulette.crypto.RoomCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

/** Values made by the iOS app's own code (frontend/utils/e2e.ts): both apps must read each other. */
class RoomCryptoTest {
    private fun bytes(s: String) = Base64.getDecoder().decode(s)
    private val key = ByteArray(32) { (it * 7).toByte() }
    private val plain = ByteArray(1000) { (it % 251).toByte() }
    private val alice = RoomCrypto.KeyPair(bytes("HBv1eyCXKN5y99NT/yzKMev2AXNdP4If9cLO+DkbO6M="), bytes("MFP74JjePQl/0jbNShFEvS6N2HCs9s9bnsKGlF5X8TQ="))
    private val bob = RoomCrypto.KeyPair(bytes("lnbsG+it0yQi1dFnBvWawWyNCCDTq/xvdf2+Fri9Ax4="), bytes("S1r6RmuZiJfI9DqsnlYme75EiBgXaJoxZHbUuKBRPTk="))

    @Test fun opensARoomKeySealedByTheIosApp() =
        assertArrayEquals(key, RoomCrypto.openRoomKey("vN5o9ftRwhGV3TBfy6ZNqGe6poCHJemM1CmzXoiPmHdUoka8na8q7FEvoTeUF/UncK7MCp6gcs8IV7iqpB3F9JWxzcFxLmHW", alice.publicBase64, bob))

    @Test fun readsMediaEncryptedByTheIosApp() = assertArrayEquals(plain, RoomCrypto.decryptMedia(bytes(MEDIA), key))

    @Test fun roundTrips() {
        val me = RoomCrypto.newKeyPair()
        assertArrayEquals(key, RoomCrypto.openRoomKey(RoomCrypto.sealRoomKey(key, bob.publicBase64, me), me.publicBase64, bob))
        assertArrayEquals(plain, RoomCrypto.decryptMedia(RoomCrypto.encryptMedia(plain, key), key))
    }

    @Test fun rejectsTamperedMedia() {
        val data = bytes(MEDIA).also { it[100] = (it[100] + 1).toByte() }
        assertThrows(Exception::class.java) { RoomCrypto.decryptMedia(data, key) }
    }

    private companion object {
        const val MEDIA =
            "TVJFMSyND6nvyTGmxFEYeUpvVHTZB2DkmyHbObW2/zT2GOQTctRLfoMPaEifKS3ZEuTPI2kKCPNWWRlqbgaZbjQD4oZvSOUGBgONREtycJWpuwqdzrTIBisGdItj7Jys2pbt1DO8CHRhBmJ2TQVjLmzDqMgV2Jvu5sVcFbpigb4Ncl06vKjlcy165tr9YRKiM6VU3ZG0mP9riayZriFPS6uAXsqYw3TgmJnQwEYDuIZW133/bWbH8MzRqy8xow4Fxur30dvX6PqLYJVLmnD6tCeb03l+4RXN5Anhw3fMZA4HN3XSYGd9ukF2nTrsfA8qsNk6yVnqema3TToJ0oJlyqrWZy/M42V15/p0narhqvpbDK6+FUKHSR04dUb/j123qi4ZGYqPHEmCnAqUNU6FTN0kd9rVHr1AFeUVBQE4NY3Ml4Si44kOV75gnV2H53GIWaxZhaQsV2JBXeQFFoX/7tnlXTDShkGhqWbQeajuatYhKW32ASbQnuTqRNziHcj13GS1dT6CXDwfeG6Lara1BVfAH1nlE9UUnwbD6omOS5u6HtO4MsIBrkF7aJ89p7Z7uLAv6rD/G4vAooI/NZbr+FfmUt7PQ/Y5qTnWhVpl3wyLeZ7xAB3ZqDd4bRjBZ3jv37PUEmzQLb2dRGl5xemMGXjwovW8CX4YEysL8wIia529TN/JqRqRFCXpBD2ojRr/O1RhJbJ6+5v7Dbg+AZyiuFpcAp3mYoV5j4+6g+DIV1pwiw1JjmFR4/aeAVZLT67a/HOemUEBkiwwtRdxx2EOraH27MzKpsck/7x9H4ULtbOekpmHOpFQxA16dIh457vszw7n3B4m2wujJqXafaFr9Gj8IQRvfyB56nuV2OTzqXrBMbDoW72s/Pm1es/3svcYnf96Kf9HUnRxva+IDE9N1gl6i5nfI+30Toh4XC0k1jw/RSIKuG1cR1dTEKtSOjk1+8OELO7wWCKxg/jIe6DTRhTmF1V6NlXfOeGU/lFHCjhibspE7HbuMLEK7Sm7Fo3CU79M6XRx9YZj3IQdcUtKh3Xn6ifVthO3pe3BWKUd/Q1BGJnlQBe9pyY7s0JFI4AXzuHD0R0ntWo1GQUmrXfjIanCdLi6y0iCbr+mYMMjJ7Gz6Aw+60f6V5fKLfzy4Uolab0errDra9vpJba7wMwI1lCM0O+I1yEH8y9w7vFvvuiXRnAV0+iUj8H5x322CwDNxC/AuQs1Fwn9koznNieH2ykW4FQpP6pzLmt7WwXFqOB8ld5MWxc0koEX5is9o68duPP0NywfJBKMH4nsvn1Unu7MvAC8O1qQ5VvDroEslzzFNwWJzKDA8e7P48iUWxgdveVfWFzQZRC1p0Yu5ZDolbGfF6e2HOoMtuFtidTjxTPfEFRZ"
    }
}
