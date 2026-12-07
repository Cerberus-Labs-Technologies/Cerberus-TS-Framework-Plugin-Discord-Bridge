package labs.cerberus.plugins.bridge

import labs.cerberus.ts.service.*
import java.net.InetSocketAddress
import java.nio.file.*
import java.util.concurrent.CountDownLatch

/** Local browser fixture: no Discord/TS sockets or real credentials. */
fun main() {
    val root = Files.createTempDirectory("bridge-ui-fixture-")
    val files = readyFiles(root.resolve("bridge"))
    val service = BridgeService(files, { _, _ -> FakeLink() })
    val tokens = TokenService(root.resolve("tokens.json"))
    val token = tokens.generate(setOf("GET /api/plugins/discord-bridge/*", "PUT /api/plugins/discord-bridge/*", "POST /api/plugins/discord-bridge/*"))
    val rest = RestService(tokens)
    rest.registerController(BridgeController(service) { listOf(BridgeChannel(2, "Bridge-Test")) }, "/api/plugins/discord-bridge")
    for (asset in listOf("index.js", "style.css")) rest.publicRoute("GET", "/$asset") {
        RestResponse(body = Files.readAllBytes(Path.of("src/main/resources/web/$asset")), contentType = if (asset.endsWith("js")) "text/javascript" else "text/css")
    }
    val html = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <link rel="stylesheet" href="/style.css"><style>body{margin:0;background:#111720;color:#e4e9f4;font:16px system-ui}input{font:inherit}</style>
        <main id="root"></main><script type="module">
        import {mount} from '/index.js';
        window.dispose = await mount(document.querySelector('#root'),{request:async(path,options={})=>{
          const response=await fetch('/api/plugins/discord-bridge'+path,{...options,headers:{...options.headers,Authorization:'Bearer $token'}});
          const data=await response.json();if(!response.ok)throw Error(data.error||'HTTP '+response.status);return data;
        }});
        </script>""".trimIndent()
    rest.publicRoute("GET", "/") { RestResponse(body = html, contentType = "text/html; charset=utf-8") }
    rest.start(InetSocketAddress("127.0.0.1", 28766))
    Runtime.getRuntime().addShutdownHook(Thread { service.close(); rest.close() })
    println("Local UI fixture ready at http://127.0.0.1:28766 (fake transports)")
    CountDownLatch(1).await()
}
