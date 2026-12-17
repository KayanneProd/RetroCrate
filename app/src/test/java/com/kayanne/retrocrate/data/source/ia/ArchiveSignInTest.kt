package com.kayanne.retrocrate.data.source.ia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveSignInTest {

    @Test
    fun `a successful sign-in keeps only the session cookies`() {
        val body = """{"success":true,"values":{"cookies":{"logged-in-sig":"SIG","logged-in-user":"me%40example.com"},
            "email":"me@example.com","itemname":"@me","s3":{"access":"A","secret":"S"},"screenname":"me"},"version":1}"""
        val result = ArchiveSignIn.parse(body, "typed@example.com")
        assertTrue(result is ArchiveSignIn.Result.SignedIn)
        val account = (result as ArchiveSignIn.Result.SignedIn).account
        assertEquals("me@example.com", account.email)
        assertEquals("logged-in-user=me%40example.com; logged-in-sig=SIG", account.cookieHeader)
    }

    @Test
    fun `archive dot org's reasons read as plain sentences`() {
        // The service's real answer for an unknown email.
        val unknown = ArchiveSignIn.parse("""{"success":false,"values":{"reason":"account_not_found"},"version":1}""", "x@y.z")
        assertEquals("archive.org has no account with that email.", (unknown as ArchiveSignIn.Result.Refused).message)
        val password = ArchiveSignIn.parse("""{"success":false,"values":{"reason":"account_bad_password"},"version":1}""", "x@y.z")
        assertTrue((password as ArchiveSignIn.Result.Refused).message.contains("password"))
        val novel = ArchiveSignIn.parse("""{"success":false,"values":{"reason":"something_new"}}""", "x@y.z")
        assertTrue(novel is ArchiveSignIn.Result.Refused)
        assertTrue(ArchiveSignIn.parse("<html>oops</html>", "x@y.z") is ArchiveSignIn.Result.Refused)
    }
}
