package com.hayrxdev.anps3

import java.net.ServerSocket
import java.net.NetworkInterface
import java.net.Inet4Address
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64
import kotlin.concurrent.thread

class ServerController(private val onButton: (Int, Boolean) -> Unit) {
    private val token = ByteArray(18).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    @Volatile private var running = false
    private var server: ServerSocket? = null
    val address: String get() = localIp()?.let { "http://$it:8765/?key=$token" } ?: "Wi-Fi IP не найден"

    fun start() {
        if (running) return
        running = true
        thread(name = "AnPS3-SC") {
            try {
                server = ServerSocket(8765)
                while (running) {
                    val socket = server!!.accept()
                    thread { handle(socket) }
                }
            } catch (_: Exception) { running = false }
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        server = null
        for (i in 0..15) onButton(i, false)
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 2500
                val input = s.getInputStream().bufferedReader()
                val request = input.readLine() ?: return
                while (true) { val line = input.readLine() ?: break; if (line.isEmpty()) break }
                val parts = request.split(" ")
                val target = parts.getOrNull(1) ?: "/"
                val path = target.substringBefore("?")
                val query = target.substringAfter("?", "")
                val args = query.split("&").mapNotNull {
                    val pair = it.split("=", limit = 2)
                    if (pair.size == 2) URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair[1], "UTF-8") else null
                }.toMap()
                val body = if (path == "/") page(args["key"] == token) else {
                    if (args["key"] == token && path == "/button") {
                        val id = args["id"]?.toIntOrNull()
                        val down = args["down"] == "1"
                        if (id != null && id in 0..15) onButton(id, down)
                    }
                    "OK"
                }
                val type = if (path == "/") "text/html; charset=utf-8" else "text/plain"
                val bytes = body.toByteArray()
                val out = s.getOutputStream()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n".toByteArray())
                out.write(bytes); out.flush()
            } catch (_: Exception) {}
        }
    }

    private fun page(valid: Boolean): String = if (!valid) "<h2>AnPS3 SC: неверный ключ подключения</h2>" else """
<!doctype html><html lang="ru"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
body{margin:0;background:#101827;color:white;font:16px Arial;touch-action:none;user-select:none}
h2{text-align:center;margin:14px}.pad{display:grid;grid-template-columns:repeat(3,76px);gap:8px;justify-content:center;margin:22px}
button{border:0;border-radius:16px;background:#263b58;color:white;font-size:23px;min-height:64px;touch-action:none}
.actions{display:grid;grid-template-columns:repeat(2,110px);gap:12px;justify-content:center}
.small{font-size:14px;color:#a9bdd5;text-align:center}
</style><h2>AnPS3 · Server Controller</h2><p class=small>Удерживай кнопки для управления</p>
<div class=pad><span></span><button data-id=4>▲</button><span></span><button data-id=6>◀</button><button data-id=3>START</button><button data-id=7>▶</button><span></span><button data-id=5>▼</button><span></span></div>
<div class=actions><button data-id=1>□</button><button data-id=8>○</button><button data-id=9>△</button><button data-id=0>✕</button><button data-id=10>L1</button><button data-id=11>R1</button></div>
<script>
const key=new URLSearchParams(location.search).get('key');
function send(id,down){fetch('/button?id='+id+'&down='+(down?1:0)+'&key='+encodeURIComponent(key),{cache:'no-store'}).catch(()=>{})}
document.querySelectorAll('button[data-id]').forEach(b=>{
 const id=b.dataset.id;
 b.addEventListener('pointerdown',e=>{e.preventDefault();b.setPointerCapture(e.pointerId);send(id,true)});
 const up=e=>{e.preventDefault();send(id,false)};
 b.addEventListener('pointerup',up);b.addEventListener('pointercancel',up);b.addEventListener('lostpointercapture',()=>send(id,false));
});
</script></html>""".trimIndent()

    private fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>().firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }?.hostAddress
    } catch (_: Exception) { null }
}
