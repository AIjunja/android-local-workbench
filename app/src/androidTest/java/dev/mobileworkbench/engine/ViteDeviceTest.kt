package dev.mobileworkbench.engine

import android.content.Context
import android.content.ContextWrapper
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.mobileworkbench.MainActivity
import dev.mobileworkbench.workspace.Workspaces
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URL

/** Opt-in: downloads React and Vite via npm inside the disposable test device's Ubuntu. */
class ViteDeviceTest {
    @Test fun installAndRenderReact() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pocketVite")=="true")
        val instr = InstrumentationRegistry.getInstrumentation()
        val app = instr.targetContext
        val fixture = File(app.cacheDir,"vite-qa").apply {mkdirs()}
        val context = object:ContextWrapper(app) {
            override fun getApplicationContext():Context = this
            override fun getFilesDir():File = fixture
        }
        val work=Workspaces(context)
        val root=work.list().firstOrNull() ?: work.create("Vite QA")
        File(root,"package.json").writeText("""{"private":true,"dependencies":{"react":"18.3.1","react-dom":"18.3.1","vite":"6.4.6"}}""")
        File(root,"index.html").writeText("""<!doctype html><main></main><script type="module" src="./src.jsx"></script>""")
        File(root,"style.css").writeText("h1 {color:rgb(12, 34, 56)}")
        File(root,"src.jsx").writeText("""import React from "react";
            import './style.css';
            import { createRoot } from 'react-dom/client';
            createRoot(document.querySelector('main')).render(<h1>Rendered {123*456}</h1>);""")
        val engine=TermuxEngine(context)
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            runBlocking {
                var rendered=false
                var installed=false
                val watchdog=launch(Dispatchers.IO){delay(300000);engine.stop()}
                val output=StringBuilder()
                try {
                    engine.run(EngineRequest(EngineKind.NPM_INSTALL,root),{
                        output.appendLine(it.text)
                        if(it.type==EventType.RESULT)installed=true
                    },{true})
                    assertTrue(output.toString().takeLast(1400),installed)
                    engine.run(EngineRequest(EngineKind.VITE,root),{ev->
                        if(ev.type==EventType.URL) {
                            assertEquals(403, (URL(ev.text).let{URL(it.protocol,it.host,it.port,"/")}.openConnection() as java.net.HttpURLConnection).responseCode)
                            val client=URL(ev.text+"@vite/client").readText()
                            val envImport=Regex("""["']([^"']+env(?:\.mjs)?)["']""").find(client)?.groupValues?.get(1)
                            if(envImport!=null) {
                                val env=URL(URL(ev.text),envImport)
                                val status=(env.openConnection() as java.net.HttpURLConnection).responseCode
                                assertEquals("env module "+env.path.removePrefix(URL(ev.text).path),200,status)
                            }
                            var view:WebView?=null
                            val title=CompletableDeferred<String>()
                            activity.onActivity { a ->
                                view=WebView(a).apply {
                                    settings.javaScriptEnabled=true
                                    settings.allowFileAccess=false
                                    settings.allowContentAccess=false
                                    a.addContentView(this,android.view.ViewGroup.LayoutParams(640,800))
                                    loadUrl(ev.text)
                                }
                            }
                            repeat(35){
                                if(!title.isCompleted) {
                                    delay(640)
                                    instr.runOnMainSync {
                                        view?.evaluateJavascript("document.querySelector('h1')?.textContent+' '+(document.querySelector('h1') ? getComputedStyle(document.querySelector('h1')).color : '')") { text ->
                                            if(text.contains("Rendered 56088 rgb(12, 34, 56)"))title.complete(text)
                                        }
                                    }
                                }
                            }
                            rendered=title.isCompleted
                            instr.runOnMainSync { view?.let { (it.parent as? android.view.ViewGroup)?.removeView(it);it.destroy() } }
                            engine.stop()
                        }else output.appendLine(ev.text)
                    },{true})
                }finally{
                    watchdog.cancel()
                    engine.stop()
                }
                assertTrue(output.toString().takeLast(1400),rendered)
            }
        }
    }
}
