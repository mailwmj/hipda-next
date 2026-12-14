package net.jejer.hipda.testing

import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineHttpTest {
    @Test
    fun testJvmRoutesExternalHttpToLoopbackOnly() {
        val selector = ProxySelector.getDefault()
        val blocked = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", 1))
        for (scheme in listOf("http", "https")) {
            for (host in listOf("4d4y.com", "www.4d4y.com", "hi-pda.com", "mirror.example")) {
                val uri = URI("$scheme://$host/forum/")
                assertEquals(uri.toString(), listOf(blocked), selector.select(uri))
            }
            for (host in listOf("localhost", "127.0.0.1", "[::1]")) {
                val uri = URI("$scheme://$host:8080/")
                assertEquals(uri.toString(), listOf(Proxy.NO_PROXY), selector.select(uri))
            }
        }
    }
}
