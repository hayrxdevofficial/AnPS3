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
<!doctype html><html lang="ru"><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover"><meta name="theme-color" content="#10151e"><title>AnPS3 Controller</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}html,body{margin:0;width:100%;height:100%;overflow:hidden;background:radial-gradient(ellipse at 50% 0,#26364c,#10151e 70%);color:#f4f7fb;font:500 14px system-ui,Arial;touch-action:none;user-select:none}
body{display:flex;flex-direction:column;padding:env(safe-area-inset-top) 12px env(safe-area-inset-bottom);min-height:100dvh}
header{height:42px;display:flex;align-items:center;justify-content:space-between;flex:none;color:#dce8f7;font-weight:750;letter-spacing:.08em}.sub{font-size:11px;color:#91a5bd;font-weight:500;letter-spacing:0}
main{flex:1;min-height:0;display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);align-items:center;gap:clamp(8px,3vw,28px);max-width:900px;width:100%;margin:auto}
.side{display:flex;align-items:center;justify-content:center;min-width:0}.dpad{width:min(42vw,250px);aspect-ratio:1;display:grid;grid-template:repeat(3,1fr)/repeat(3,1fr);gap:5px}
button{border:1px solid #52647b;background:linear-gradient(145deg,#34465e,#1b293b);color:#f7faff;box-shadow:0 5px 0 #0b111a,0 8px 18px #0006;touch-action:none;display:flex;align-items:center;justify-content:center;font-weight:800}
button:active,.pressed{filter:brightness(1.35);transform:translateY(3px);box-shadow:0 2px 0 #0b111a,0 4px 10px #0006;border-color:#9dc8ff}
.dir{border-radius:12px;font-size:clamp(20px,5vw,34px)}.empty{visibility:hidden}
.center{display:flex;gap:10px;align-items:center;justify-content:center;margin-top:12px}.sys{border-radius:20px;padding:10px 18px;font-size:11px;min-width:64px}
.face{width:min(17vw,84px);aspect-ratio:1;border-radius:50%;font-size:clamp(20px,5vw,30px);position:absolute}
.facewrap{width:min(42vw,250px);aspect-ratio:1;position:relative}
#b9{top:0;left:50%;transform:translateX(-50%)}#b8{right:0;top:50%;transform:translateY(-50%)}#b0{bottom:0;left:50%;transform:translateX(-50%)}#b1{left:0;top:50%;transform:translateY(-50%)}
#b9:active,#b8:active,#b0:active,#b1:active{transform:translateY(3px)}
.shoulders{display:flex;gap:8px;justify-content:center;margin-top:14px}.shoulders button{border-radius:10px;padding:10px 13px;min-width:52px}
footer{text-align:center;color:#8194aa;font-size:10px;padding:8px 0 3px;flex:none}
@media(orientation:portrait){main{grid-template-columns:1fr 1fr;gap:4px}.dpad,.facewrap{width:min(44vw,220px)}.sys{padding:8px 12px}}
@media(orientation:landscape){body{padding-left:max(16px,env(safe-area-inset-left));padding-right:max(16px,env(safe-area-inset-right))}header{height:30px}main{max-width:1000px}.dpad,.facewrap{width:min(34vh,240px)}footer{padding:2px}}
</style></head><body>
<header><span>AnPS3 <span style="color:#7fb8ff">SC</span></span><span class="sub">WIRELESS GAMEPAD</span></header>
<main>
<section class="side"><div><div class="dpad">
<button class="dir empty"></button><button class="dir" data-id="4">▲</button><button class="dir empty"></button>
<button class="dir" data-id="6">◀</button><button class="dir" data-id="2" style="font-size:10px">SELECT</button><button class="dir" data-id="7">▶</button>
<button class="dir empty"></button><button class="dir" data-id="5">▼</button><button class="dir empty"></button>
</div><div class="center"><button class="sys" data-id="14">L3</button><button class="sys" data-id="3">START</button></div><div class="shoulders"><button data-id="10">L1</button><button data-id="12">L2</button></div></div></section>
<section class="side"><div><div class="facewrap">
<button id="b9" class="face" data-id="9">△</button><button id="b8" class="face" data-id="8">○</button><button id="b0" class="face" data-id="0">×</button><button id="b1" class="face" data-id="1">□</button>
</div><div class="center"><button class="sys" data-id="15">R3</button></div><div class="shoulders"><button data-id="11">R1</button><button data-id="13">R2</button></div></div></section>
</main><footer>Можно одновременно удерживать несколько кнопок · Поверни телефон для широкого режима</footer>
<script>
const key=new URLSearchParams(location.search).get('key'), active=new Map();
function send(id,down){fetch('/button?id='+id+'&down='+(down?1:0)+'&key='+encodeURIComponent(key),{cache:'no-store',keepalive:true}).catch(()=>{})}
function release(id,el){if(active.has(id)){active.delete(id);send(id,false)}if(el)el.classList.remove('pressed')}
document.querySelectorAll('button[data-id]').forEach(el=>{
 const id=Number(el.dataset.id);
 el.addEventListener('pointerdown',e=>{e.preventDefault();el.setPointerCapture(e.pointerId);active.set(id,e.pointerId);el.classList.add('pressed');send(id,true);if(navigator.vibrate)navigator.vibrate(8)});
 const up=e=>{e.preventDefault();release(id,el)};
 el.addEventListener('pointerup',up);el.addEventListener('pointercancel',up);el.addEventListener('lostpointercapture',()=>release(id,el));
});
addEventListener('pagehide',()=>{for(const id of active.keys())send(id,false);active.clear()});
</script></body></html>""".trimIndent()

    private fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>().firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }?.hostAddress
    } catch (_: Exception) { null }
}
