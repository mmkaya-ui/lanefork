// Changed for Rethink Multi in 2026, see NOTICE.
/*
 * Copyright 2026 Rethink DNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.net.go

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class RemoteServiceConfigTest {

    // user-info portion of scheme://user:pass@:port
    private fun userInfo(url: String): String {
        return url.substringAfter("://").substringBefore('@')
    }

    // go's url parser only percent-decodes, never turns + into a space
    private fun decodedUserInfo(url: String): List<String> {
        return userInfo(url).split(':').map { URLDecoder.decode(it, Charsets.UTF_8) }
    }

    @Test
    fun authNeedsBothFields() {
        val none = RemoteServiceConfig(port = 1080)
        assertFalse(none.hasAuth)
        assertTrue(none.isValid)

        val both = RemoteServiceConfig(port = 1080, userName = "user", password = "secret")
        assertTrue(both.hasAuth)
        assertTrue(both.isValid)

        val userOnly = RemoteServiceConfig(port = 1080, userName = "user")
        assertFalse(userOnly.hasAuth)
        assertFalse(userOnly.isValid)

        val passwordOnly = RemoteServiceConfig(port = 1080, password = "secret")
        assertFalse(passwordOnly.hasAuth)
        assertFalse(passwordOnly.isValid)
    }

    @Test
    fun outOfRangeOrPrivilegedPortFailsValidation() {
        assertFalse(RemoteServiceConfig(port = -1).isValid)
        assertFalse(RemoteServiceConfig(port = 80).isValid)
        assertFalse(RemoteServiceConfig(port = 1023).isValid)
        assertFalse(RemoteServiceConfig(port = 65536).isValid)
        assertTrue(RemoteServiceConfig().isValid)
        assertTrue(RemoteServiceConfig(port = 1024).isValid)
        assertTrue(RemoteServiceConfig(port = 65535).isValid)
    }

    @Test
    fun whitespaceOnlyCredentialsFailValidation() {
        assertFalse(RemoteServiceConfig(userName = "user", password = "   ").isValid)
        assertFalse(RemoteServiceConfig(userName = "   ", password = "secret").isValid)
        assertFalse(RemoteServiceConfig(userName = "   ", password = "   ").hasAuth)
    }

    @Test
    fun urlWithoutAuthCarriesNoUserInfo() {
        assertEquals("socks5://:1080", RemoteServiceConfig(port = 1080).url("socks5"))
        assertEquals("http://:0", RemoteServiceConfig().url("http"))
    }

    @Test
    fun halfSetCredentialsCarryNoUserInfo() {
        assertEquals("socks5://:1080", RemoteServiceConfig(port = 1080, userName = "user").url("socks5"))
    }

    @Test
    fun userInfoSurvivesPercentDecoding() {
        val user = "us er@:/*+#~%'\"!?&=,\$;é"
        val password = "p@ss w:rd/#@+*~%"
        val url = RemoteServiceConfig(port = 1080, userName = user, password = password).url("socks5")
        val info = userInfo(url)

        assertFalse(info, info.contains("+"))
        assertFalse(info, info.contains(" "))
        assertEquals(":1080", url.substringAfter('@'))
        assertEquals(listOf(user, password), decodedUserInfo(url))
    }

    @Test
    fun userInfoIsSingleFieldWide() {
        val url = RemoteServiceConfig(port = 1080, userName = "a:b", password = "c@d").url("http")
        assertEquals("a%3Ab:c%40d", userInfo(url))
        assertEquals(":1080", url.substringAfter('@'))
    }

    @Test
    fun urlBindsSpecificIpv4AndIpv6Hosts() {
        val noAuthSocks = RemoteServiceConfig(port = 1080)
        assertEquals("socks5://:1080", noAuthSocks.url("socks5"))
        assertEquals("socks5://:1080", noAuthSocks.url("socks5", "   "))
        assertEquals("socks5://192.168.1.23:1080", noAuthSocks.url("socks5", "192.168.1.23"))
        assertEquals("socks5://[fd00::1]:1080", noAuthSocks.url("socks5", "fd00::1"))
        assertEquals("socks5://[fd00::1]:1080", noAuthSocks.url("socks5", "[fd00::1]"))

        val noAuthHttp = RemoteServiceConfig(port = 8080)
        assertEquals("http://[fe80::1]:8080", noAuthHttp.url("http", "fe80::1%wlan0"))
        assertEquals("http://[fe80::1]:8080", noAuthHttp.url("http", "[fe80::1%eth0]"))

        val authSocks = RemoteServiceConfig(port = 1080, userName = "user name", password = "p@ss:1")
        val authIpv6Url = authSocks.url("socks5", "fe80::2%wlan0")
        assertTrue(authIpv6Url.endsWith("@[fe80::2]:1080"))
        assertEquals(listOf("user name", "p@ss:1"), decodedUserInfo(authIpv6Url))
    }

    @Test
    fun toStringHidesTheLogin() {
        val secretCfg = RemoteServiceConfig(port = 1080, userName = "alice", password = "s3cr3t-password")
        val rendered = secretCfg.toString()
        assertFalse(rendered.contains("alice"))
        assertFalse(rendered.contains("s3cr3t-password"))
        assertTrue(rendered.contains("port=1080"))
    }
}
