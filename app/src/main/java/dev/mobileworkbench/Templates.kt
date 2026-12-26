package dev.mobileworkbench

import java.io.File
import dev.mobileworkbench.workspace.Workspaces
import org.json.JSONObject

enum class Template(val label:String,val nameHint:String,val hint:String) {
    WEB("웹앱","한 걸음","할 일 목록을 만들고 바로 실행해요. 인터넷이 필요 없어요."),
    REACT("React","우리 팀 점수판","점수판 예제예요. 개발 도구에서 패키지를 설치한 뒤 Vite 서버를 열어 주세요."),
    PYTHON("Python","첫 계산","main.py를 만들어요. 파일을 열고 실행을 누르면 결과를 확인할 수 있어요."),
    BLANK("빈 폴더","새 프로젝트","파일을 직접 추가하거나 Claude에게 작업을 요청하세요.")
}

fun Workspaces.startWith(name:String,kind:Template):File = when(kind) {
    Template.WEB -> create(name,true)
    Template.BLANK -> create(name)
    Template.PYTHON -> importProject(name,mapOf("main.py" to "a, b = 123, 456\nprint(f'{a} × {b} = {a * b}')\n".toByteArray()))
    Template.REACT -> importProject(name,mapOf(
        "package.json" to """{
  "private": true,
  "scripts": { "dev": "vite" },
  "dependencies": { "react": "18.3.1", "react-dom": "18.3.1", "vite": "6.4.6" }
}
""".toByteArray(),
        "index.html" to """<!doctype html>
<html lang="ko"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>우리 팀 점수판</title></head>
<body style="margin:0"><main></main><script type="module" src="./src.jsx"></script></body></html>
""".toByteArray(),
        "src.jsx" to """import React, {useState} from 'react'
import {createRoot} from 'react-dom/client'
import './style.css'

function Scoreboard() {
  const [scores, setScores] = useState([0, 0])
  function add(i, delta) {
    setScores(scores.map((s, n) => n === i ? Math.max(0, s + delta) : s))
  }
  return <>
    <h1>우리 팀 점수판</h1>
    <p>팀 이름을 눌러 1점씩 올려 보세요.</p>
    <section>
      {['블루', '레드'].map((team, i) =>
        <article key={team}>
          <button onClick={() => add(i, 1)}>{team}<b>{scores[i]}</b></button>
          <button onClick={() => add(i, -1)}>1점 빼기</button>
        </article>
      )}
    </section>
    <button onClick={() => setScores([0, 0])}>다시 시작</button>
  </>
}
createRoot(document.querySelector('main')).render(<Scoreboard/>)
""".toByteArray(),
        "style.css" to """body { font:16px system-ui; background:#f5f7fc; color:#172137; }
main { padding:22px; max-width:430px; margin:auto; }
h1 { margin:12px 0 0; font-size:26px; }
p { color:#58677e; font-size:14px; }
section { display:grid; grid-template-columns:1fr 1fr; gap:10px; margin:30px 0 14px; }
button { border:0; padding:16px; border-radius:17px; width:100%; background:#fff; color:#364153; font:inherit; cursor:pointer; }
article button:first-child { color:white; font-weight:700; margin-bottom:9px; background:#2065ed; }
article:last-child button:first-child { background:#cd3e54; }
button:active { transform:scale(.98); }
b { display:block; margin:23px 0; font-size:clamp(32px,11vw,52px); }
""".toByteArray()))
}

internal fun usesVite(root:File):Boolean = runCatching {
    val file=File(root,"package.json")
    if (!file.isFile || file.length()>262144) false
    else {
        val pkg = JSONObject(file.readText())
        pkg.optJSONObject("dependencies")?.has("vite")==true || pkg.optJSONObject("devDependencies")?.has("vite")==true
    }
}.getOrDefault(false)
