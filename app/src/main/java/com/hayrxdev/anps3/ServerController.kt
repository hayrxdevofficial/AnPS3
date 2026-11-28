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
    private val token = ByteArray(18).also { SecureRandom().nextBytes(it) }
        .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    @Volatile private var running = false
    @Volatile private var server: ServerSocket? = null
    val address: String get() = localIp()?.let { "http://$it:8765/?key=$token" } ?: "Wi-Fi IP не найден"

    fun start() {
        if (running) return
        running = true
        thread(name = "AnPS3-SC") {
            try {
                val socket = ServerSocket(8765)
                server = socket
                while (running) {
                    val client = socket.accept()
                    thread(name = "AnPS3-SC-client") { handle(client) }
                }
            } catch (_: Exception) {
                running = false
            }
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
                val target = request.split(" ").getOrNull(1) ?: "/"
                val path = target.substringBefore("?")
                val args = target.substringAfter("?", "").split("&").mapNotNull {
                    val pair = it.split("=", limit = 2)
                    if (pair.size == 2) URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair[1], "UTF-8") else null
                }.toMap()
                val authorized = args["key"] == token
                val body = when {
                    path == "/" -> page(authorized)
                    path == "/button" && authorized -> {
                        val id = args["id"]?.toIntOrNull()
                        if (id != null && id in 0..15) onButton(id, args["down"] == "1")
                        "OK"
                    }
                    else -> "Not found"
                }
                val status = if (path == "/" || authorized) "200 OK" else "403 Forbidden"
                val type = if (path == "/") "text/html; charset=utf-8" else "text/plain; charset=utf-8"
                val bytes = body.toByteArray(Charsets.UTF_8)
                val out = s.getOutputStream()
                out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n".toByteArray())
                out.write(bytes)
                out.flush()
            } catch (_: Exception) {}
        }
    }

    private fun page(valid: Boolean): String = if (!valid) """
<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="theme-color" content="#101722">
<title>AnPS3 SC</title>
<style>body{background:#101722;color:#fff;font:16px system-ui;text-align:center;padding:24px}</style>
<h2>AnPS3 SC</h2><p>Неверный ключ подключения. Открой ссылку, показанную на планшете.</p>
""".trimIndent() else """
<!doctype html>
<html lang="ru">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<meta name="theme-color" content="#101722">
<title>AnPS3 · Controller</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{margin:0;width:100%;height:100%;overflow:hidden;background:radial-gradient(ellipse at center,#1d3048,#0b111b 75%);color:#eef5ff;font:14px system-ui;touch-action:none;user-select:none}
body{padding: max(8px,env(safe-area-inset-top)) max(10px,env(safe-area-inset-right)) max(8px,env(safe-area-inset-bottom)) max(10px,env(safe-area-inset-left));display:flex;flex-direction:column}
header{height:34px;flex:none;display:flex;align-items:center;justify-content:center;gap:8px;color:#a9c3e2;font-weight:700;letter-spacing:.12em;font-size:12px}
header b{color:#fff}
.controller{flex:1;min-height:0;display:grid;grid-template-columns:minmax(130px,1fr) minmax(110px,.7fr) minmax(150px,1fr);align-items:center;gap:clamp(8px,3vw,30px);max-width:900px;width:100%;margin:auto}
.side{display:flex;align-items:center;justify-content:center;position:relative;min-width:0}
.dpad{display:grid;grid-template-columns:repeat(3,min(18vw,66px));grid-template-rows:repeat(3,min(18vw,66px));gap:4px}
.key{border:1px solid #49617f;background:linear-gradient(145deg,#344c6b,#1b2b41 70%);color:#f2f7ff;border-radius:14px;box-shadow:0 5px 0 #0a111c,0 7px 15px #0008,inset 0 1px #ffffff24;font-weight:800;font-size:clamp(16px,4vw,23px);display:flex;align-items:center;justify-content:center;touch-action:none;outline:none}
.key.down{transform:translateY(4px);box-shadow:0 1px 0 #0a111c,inset 0 2px 9px #0008;background:linear-gradient(145deg,#547ca8,#2b4564);border-color:#8bb9eb}
.dpad .key{border-radius:12px}
.up{grid-area:1/2}.left{grid-area:2/1}.right{grid-area:2/3}.dpad-down{grid-area:3/2}
.center{display:flex;flex-direction:column;align-items:center;gap:16px}
.brand{font-size:clamp(18px,3vw,27px);font-weight:900;letter-spacing:.08em;color:#d9eaff}
.brand span{color:#5da7ff}
.midkeys{display:flex;gap:10px}
.midkeys .key{font-size:11px;letter-spacing:.08em;min-width:62px;height:34px;border-radius:20px}
.shoulders{position:absolute;top:4%;left:0;right:0;display:flex;justify-content:space-between;gap:8px}
.shoulders .key{font-size:12px;height:34px;min-width:48px;border-radius:12px}
.faces{display:grid;grid-template-columns:repeat(3,min(17vw,62px));grid-template-rows:repeat(3,min(17vw,62px));gap:5px}
.faces .key{border-radius:50%;font-size:clamp(20px,5vw,29px)}
.triangle{grid-area:1/2;color:#70d7a0}.square{grid-area:2/1;color:#d0a5ff}.circle{grid-area:2/3;color:#ff9ca7}.cross{grid-area:3/2;color:#83c4ff}
footer{flex:none;text-align:center;height:22px;color:#7189a7;font-size:10px;letter-spacing:.04em}
@media (orientation:portrait){
 .controller{grid-template-columns:1fr 1fr;grid-template-rows:1fr 1fr;gap:2px 8px}
 .center{grid-column:1/-1;grid-row:1;gap:6px;align-self:end}
 .leftside{grid-column:1;grid-row:2;align-self:center}
 .rightside{grid-column:2;grid-row:2;align-self:center}
 .shoulders{top:2px}
 .dpad{grid-template-columns:repeat(3,min(17vw,60px));grid-template-rows:repeat(3,min(17vw,60px))}
 .faces{grid-template-columns:repeat(3,min(16vw,58px));grid-template-rows:repeat(3,min(16vw,58px))}
 .brand{font-size:17px}.center{gap:5px}.midkeys{gap:6px}
}
@media (max-height:420px) and (orientation:landscape){
 header{height:20px}.controller{gap:8px}.shoulders .key{height:28px}
 .dpad{grid-template-columns:repeat(3,min(14vh,54px));grid-template-rows:repeat(3,min(14vh,54px))}
 .faces{grid-template-columns:repeat(3,min(14vh,54px));grid-template-rows:repeat(3,min(14vh,54px))}
 footer{height:14px}
}
</style>
</head>
<body>
<header><b>AnPS3</b> <span>•</span> SERVER CONTROLLER</header>
<main class="controller">
 <section class="side leftside">
  <div class="dpad">
   <button class="key up" data-id="4" aria-label="Вверх">▲</button>
   <button class="key left" data-id="6" aria-label="Влево">◀</button>
   <button class="key right" data-id="7" aria-label="Вправо">▶</button>
   <button class="key dpad-down" data-id="5" aria-label="Вниз">▼</button>
  </div>
 </section>
 <section class="center">
  <div class="brand">AN<span>PS3</span></div>
  <div class="midkeys">
   <button class="key" data-id="2">SELECT</button>
   <button class="key" data-id="3">START</button>
  </div>
 </section>
 <section class="side rightside">
  <div class="shoulders">
   <button class="key" data-id="10">L1</button><button class="key" data-id="12">L2</button>
   <button class="key" data-id="13">R2</button><button class="key" data-id="11">R1</button>
  </div>
  <div class="faces">
   <button class="key triangle" data-id="9">△</button>
   <button class="key square" data-id="1">□</button>
   <button class="key circle" data-id="8">○</button>
   <button class="key cross" data-id="0">×</button>
  </div>
 </section>
</main>
<footer>Можно удерживать и нажимать несколько кнопок одновременно</footer>
<script>
const key=new URLSearchParams(location.search).get('key');
const active=new Map();
function send(id,down){fetch('/button?id='+id+'&down='+(down?1:0)+'&key='+encodeURIComponent(key),{cache:'no-store',keepalive:true}).catch(()=>{})}
function releasePointer(el,pointerId){
 const id=el.dataset.id, set=active.get(id);
 if(!set)return;
 set.delete(pointerId);
 if(set.size===0){active.delete(id);el.classList.remove('down');send(id,false)}
}
document.querySelectorAll('button[data-id]').forEach(el=>{
 const id=el.dataset.id;
 el.addEventListener('contextmenu',e=>e.preventDefault());
 el.addEventListener('pointerdown',e=>{
  e.preventDefault();
  try{el.setPointerCapture(e.pointerId)}catch(_){}
  let set=active.get(id);
  if(!set){set=new Set();active.set(id,set);el.classList.add('down');send(id,true)}
  set.add(e.pointerId);
 });
 const end=e=>{e.preventDefault();releasePointer(el,e.pointerId)};
 el.addEventListener('pointerup',end);
 el.addEventListener('pointercancel',end);
 el.addEventListener('lostpointercapture',e=>releasePointer(el,e.pointerId));
});
function releaseAll(){
 document.querySelectorAll('button[data-id]').forEach(el=>{
  const id=el.dataset.id;
  if(active.has(id)){active.delete(id);el.classList.remove('down');send(id,false)}
 });
}
window.addEventListener('blur',releaseAll);
document.addEventListener('visibilitychange',()=>{if(document.hidden)releaseAll()});
</script>
</body></html>
""".trimIndent()

    private fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }?.hostAddress
    } catch (_: Exception) { null }
}
