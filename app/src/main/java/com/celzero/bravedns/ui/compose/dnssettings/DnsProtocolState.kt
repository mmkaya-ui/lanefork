// Changed for Rethink Multi in 2026, see NOTICE.
package com.celzero.bravedns.ui.compose.dnssettings
import androidx.compose.runtime.*
class DnsProtocolCard {
    var strokeWidth by mutableStateOf(0)
    var strokeColor by mutableStateOf(0)
    var onClick by mutableStateOf<() -> Unit>({})
}
class DnsProtocolState {
    val abbrDnscrypt = DnsControl()
    val abbrDnsproxy = DnsControl()
    val abbrDoh = DnsControl()
    val abbrDot = DnsControl()
    val abbrOdoh = DnsControl()
    val cardDnscrypt = DnsProtocolCard()
    val cardDnsproxy = DnsProtocolCard()
    val cardDoh = DnsProtocolCard()
    val cardDot = DnsProtocolCard()
    val cardOdoh = DnsProtocolCard()
    val initialDnscrypt = DnsControl()
    val initialDnsproxy = DnsControl()
    val initialDoh = DnsControl()
    val initialDot = DnsControl()
    val initialOdoh = DnsControl()
}
