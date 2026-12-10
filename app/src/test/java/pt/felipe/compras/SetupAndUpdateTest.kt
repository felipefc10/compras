package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.felipe.compras.data.FirebaseConfig
import pt.felipe.compras.data.Invite
import pt.felipe.compras.data.Release
import pt.felipe.compras.data.Updater

class SetupAndUpdateTest {
    private val cfg = FirebaseConfig("demo-project", "1:123:android:abc", "AIzaTEST", "123-web.apps.googleusercontent.com")

    @Test fun `an invite survives being sent inside a chat message`() {
        val invite = Invite(cfg, "ABCDEFGHJKLM")
        val text = "Convite para a lista. Cola isto:\n\n${invite.encode()}\n"
        assertEquals(invite, Invite.find(text))
    }

    @Test fun `an invite with no list and no Google sign-in`() {
        val invite = Invite(cfg.copy(webClientId = null))
        assertEquals(invite, Invite.find(invite.encode()))
    }

    @Test fun `a chat app that wraps the line still leaves a readable invite`() {
        val code = Invite(cfg, "ABCDEFGHJKLM").encode()
        val wrapped = code.chunked(30).joinToString("\n")
        assertEquals(Invite(cfg, "ABCDEFGHJKLM"), Invite.find(wrapped))
    }

    @Test fun `a list code, a cut invite or a wrong app id are not invites`() {
        assertNull(Invite.find("ABCD-EFGH-JKLM"))
        assertNull(Invite.find(Invite(cfg).encode().dropLast(12)))
        assertNull(Invite.find(Invite(cfg.copy(appId = "web-app")).encode()))
    }

    @Test fun `the invite a person's Claude writes by hand is read too`() {
        // As SETUP-FIREBASE.md tells it to make one: base64url of the JSON, padding allowed.
        val json = """{"firebase":{"projectId":"demo-project","appId":"1:123:android:abc","apiKey":"AIzaTEST"}}"""
        val b64 = java.util.Base64.getUrlEncoder().encodeToString(json.toByteArray())
        assertEquals(Invite(cfg.copy(webClientId = null)), Invite.find("COMPRAS:$b64"))
    }

    @Test fun `GitHub's latest release gives the version code and the APK`() {
        val body = """{"tag_name":"v2.0.140","name":"Compras 2.0.140","assets":[
            {"name":"notes.txt","browser_download_url":"https://x/notes.txt"},
            {"name":"Compras.apk","browser_download_url":"https://github.com/felipefc10/compras/releases/download/v2.0.140/Compras.apk"}]}"""
        assertEquals(
            Release(140, "2.0.140", "https://github.com/felipefc10/compras/releases/download/v2.0.140/Compras.apk"),
            Updater.parse(body),
        )
    }

    @Test fun `a release without the APK is no update`() {
        assertNull(Updater.parse("""{"tag_name":"v2.0.141","assets":[]}"""))
        assertNull(Updater.parse("""{"message":"Not Found"}"""))
    }
}
