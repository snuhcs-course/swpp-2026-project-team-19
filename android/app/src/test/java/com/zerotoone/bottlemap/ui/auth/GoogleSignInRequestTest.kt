package com.zerotoone.bottlemap.ui.auth

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoogleSignInRequestTest {
    @Test fun loginButtonUsesTheGoogleOptionThatCanAddAnAccount() {
        val clientId = "test-client.apps.googleusercontent.com"
        val hashedNonce = "a1".repeat(32)
        val request = googleSignInRequest(clientId, hashedNonce)

        val option = request.credentialOptions.single() as GetSignInWithGoogleOption
        assertEquals(clientId, option.serverClientId)
        assertEquals(hashedNonce, option.nonce)
    }
}
