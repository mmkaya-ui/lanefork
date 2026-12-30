// Changed for Lanefork in 2026, see NOTICE.
package com.celzero.bravedns.net.manager

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Protocol
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
class ConnectionTracerTest {

    private lateinit var connectionTracer: ConnectionTracer
    private val context = mockk<Context>(relaxed = true)
    private val connectivityManager = mockk<ConnectivityManager>(relaxed = true)

    @Before
    fun setup() {
        every { context.getSystemService(Context.CONNECTIVITY_SERVICE) } returns connectivityManager
        connectionTracer = ConnectionTracer(context)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `getUidQ should return UID from ConnectivityManager on API 29+`() = runTest {
        val protocol = Protocol.TCP.protocolType
        val srcIp = "10.111.222.1"
        val srcPort = 12345
        val dstIp = "8.8.8.8"
        val dstPort = 443
        val expectedUid = 10001

        every { 
            connectivityManager.getConnectionOwnerUid(
                protocol, 
                any<InetSocketAddress>(), 
                any<InetSocketAddress>()
            ) 
        } returns expectedUid

        val uid = connectionTracer.getUidQ(protocol, srcIp, srcPort, dstIp, dstPort)

        assertEquals(expectedUid, uid)
        
        // Verify that the call was made with correct addresses
        verify {
            connectivityManager.getConnectionOwnerUid(
                protocol,
                match { it.address.hostAddress == srcIp && it.port == srcPort },
                match { it.address.hostAddress == dstIp && it.port == dstPort }
            )
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `getUidQ should return invalid UID for unsupported protocols`() = runTest {
        val protocol = 99 // Unsupported
        val uid = connectionTracer.getUidQ(protocol, "1.1.1.1", 80, "2.2.2.2", 80)
        assertEquals(Constants.INVALID_UID, uid)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `getUidQ should retry with port 0 for UDP when first attempt fails`() = runTest {
        val protocol = Protocol.UDP.protocolType
        val srcIp = "10.111.222.1"
        val srcPort = 12345
        val dstIp = "8.8.8.8"
        val dstPort = 443
        val expectedUid = 10002

        // First call fails (returns INVALID_UID); the destination (remote) address
        // carries dstPort on the initial attempt
        every {
            connectivityManager.getConnectionOwnerUid(
                protocol,
                any(),
                match { it.port == dstPort }
            )
        } returns Constants.INVALID_UID

        // Retry call with port 0 succeeds
        every { 
            connectivityManager.getConnectionOwnerUid(
                protocol, 
                any(), 
                match { it.port == 0 }
            ) 
        } returns expectedUid

        val uid = connectionTracer.getUidQ(protocol, srcIp, srcPort, dstIp, dstPort)

        assertEquals(expectedUid, uid)
        verify(exactly = 2) { connectivityManager.getConnectionOwnerUid(any(), any(), any()) }
    }

    private val udp = Protocol.UDP.protocolType
    private val tcp = Protocol.TCP.protocolType

    /** What android knows: the app behind a port of this phone, as long as the connection is open. */
    private fun open(vararg ports: Pair<Int, Int>) {
        every { connectivityManager.getConnectionOwnerUid(any(), any(), any()) } answers {
            ports.toMap()[secondArg<InetSocketAddress>().port] ?: Constants.INVALID_UID
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `a closed connection belongs to the only app that talks to its address`() = runTest {
        open(1 to 10001)
        assertEquals(10001, connectionTracer.getUidQ(tcp, "10.1.1.1", 1, "8.8.8.8", 443))
        assertEquals(10001, connectionTracer.getUidQ(tcp, "10.1.1.1", 9, "8.8.8.8", 443))
        assertEquals(Constants.INVALID_UID, connectionTracer.getUidQ(tcp, "10.1.1.1", 9, "8.8.4.4", 443))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `a closed connection is not given to one of several apps`() = runTest {
        open(1 to 10001, 2 to 10002)
        for (port in listOf(1, 2, 1)) connectionTracer.getUidQ(tcp, "10.1.1.1", port, "8.8.8.8", 443)
        assertEquals(Constants.INVALID_UID, connectionTracer.getUidQ(tcp, "10.1.1.1", 9, "8.8.8.8", 443))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `a name lookup is never given to the app that asked before`() = runTest {
        open(1 to 10001)
        for (server in listOf("10.111.222.3", "fd66:f83a:c650::3")) {
            assertEquals(10001, connectionTracer.getUidQ(udp, "10.1.1.1", 1, server, 53))
            assertEquals(Constants.INVALID_UID, connectionTracer.getUidQ(udp, "10.1.1.1", 9, server, 53))
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `an open socket counts more than what was seen before`() = runTest {
        open(1 to 10001)
        assertEquals(10001, connectionTracer.getUidQ(udp, "10.1.1.1", 1, "8.8.8.8", 443))
        // sends without having connected, so android knows it without the other side only
        every { connectivityManager.getConnectionOwnerUid(any(), any(), any()) } answers {
            if (secondArg<InetSocketAddress>().port == 2 && thirdArg<InetSocketAddress>().address.isAnyLocalAddress) 10002 else Constants.INVALID_UID
        }
        assertEquals(10002, connectionTracer.getUidQ(udp, "10.1.1.1", 2, "8.8.8.8", 443))
    }
}
