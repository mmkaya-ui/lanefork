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

import java.net.URI
import java.net.URLEncoder

/** Listener settings for a proxy server that guests connect to; port 0 lets go pick a free port. */
data class RemoteServiceConfig(
    val port: Int = AUTO_PORT,
    val userName: String = "",
    val password: String = ""
) {
    override fun toString(): String {
        val redactedUser = if (userName.isBlank()) "" else "***"
        val redactedPass = if (password.isBlank()) "" else "***"
        return "RemoteServiceConfig(port=$port, userName=$redactedUser, password=$redactedPass)"
    }

    // socks5 turns auth on only when both are set
    val hasAuth: Boolean
        get() = userName.isNotBlank() && password.isNotBlank()

    // a half-set pair would silently run an open socks5 proxy
    val isValid: Boolean
        get() = (port == AUTO_PORT || port in MIN_PORT..MAX_PORT) && userName.isBlank() == password.isBlank()

    // scheme://[user:pass@][host]:port, with user-info encoded for go's url parser
    fun url(scheme: String, bindHost: String = ""): String {
        val auth = if (hasAuth) "${encodeUserInfo(userName)}:${encodeUserInfo(password)}@" else ""
        return runCatching { URI.create("$scheme://$auth${hostForUrl(bindHost)}:$port").toASCIIString() }
            .getOrDefault("")
    }

    private fun hostForUrl(bindHost: String): String {
        val host = bindHost.trim().removeSurrounding("[", "]").substringBefore('%').trim()
        return if (host.contains(':')) "[$host]" else host
    }

    private fun encodeUserInfo(value: String): String {
        return URLEncoder.encode(value, Charsets.UTF_8.name())
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")
    }

    companion object {
        const val AUTO_PORT = 0

        // apps cannot bind privileged ports
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535
    }
}
