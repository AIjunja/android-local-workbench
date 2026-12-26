package dev.mobileworkbench.workspace

internal val STARTER = """
<!doctype html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>한 걸음</title>
<style>
:root{color-scheme:light dark;--paper:#f6f8fc;--ink:#18243c;--muted:#647188;--line:#e4eaf4;--main:#2267e7;--card:white}
@media(prefers-color-scheme:dark){:root{--paper:#111621;--ink:#eff4ff;--muted:#a6b6cc;--card:#1e2737;--line:#333f53;--main:#669bff}}
*{box-sizing:border-box}
body{margin:0;font:16px system-ui,sans-serif;color:var(--ink);background:var(--paper)}
main{max-width:480px;margin:auto;padding:32px 22px}
header{display:flex;justify-content:space-between;align-items:center;font-size:14px;color:var(--muted)}
strong{color:var(--main);font-size:17px}
h1{margin:34px 0 8px;font-size:29px;letter-spacing:-1px}
p{margin:0 0 18px;color:var(--muted)}
progress{appearance:none;width:100%;height:7px;border:0;border-radius:8px;overflow:hidden;background:var(--line);accent-color:var(--main)}
progress::-webkit-progress-bar{background:var(--line)}
progress::-webkit-progress-value{background:var(--main);transition:width .24s}
section{border-radius:20px;margin:26px 0 18px;padding:0 18px;background:var(--card)}
label{display:flex;gap:12px;align-items:center;min-height:63px;overflow-wrap:anywhere}
label+label{border-top:1px solid var(--line)}
input[type=checkbox]{accent-color:var(--main);width:21px;height:21px;flex:none}
input:checked+span{color:var(--muted);text-decoration:line-through}
form{display:flex;gap:8px}
input[type=text]{flex:1;min-width:0;background:var(--card);padding:15px;border:1px solid var(--line);border-radius:14px;font:inherit}
button{border:0;border-radius:14px;background:#2267e7;color:white;font:inherit;font-weight:600;padding:0 20px}
</style>
</head>
<body>
<main>
<header><strong>한 걸음</strong><time></time></header>
<h1>오늘 해볼 일</h1>
<p aria-live="polite"></p><progress aria-label="완료한 일"></progress>
<section></section>
<form><input type="text" placeholder="새로운 할 일" aria-label="새로운 할 일" maxlength="70" required><button>추가</button></form>
</main>
<script>
const find = name => document.querySelector(name)
find('time').textContent = new Date().toLocaleDateString('ko-KR', {month:'long',day:'numeric',weekday:'short'})
function update() {
  const done = document.querySelectorAll(':checked').length
  const total = document.querySelectorAll('label').length
  find('progress').max = total
  find('progress').value = done
  find('p').textContent = total === done ? '다 해냈어요!' : total+'개 중 '+done+'개 완료'
}
function add(title) {
  const label = document.createElement('label')
  const box = document.createElement('input')
  const text = document.createElement('span')
  box.type = 'checkbox'
  box.onchange = update
  text.textContent = title
  label.append(box,text)
  find('section').append(label)
  update()
}
;['물 한 잔 마시기','10분 산책하기','첫 웹앱 고쳐보기'].forEach(add)
find('form').onsubmit = event => {
  event.preventDefault()
  const input = find('form input')
  if (input.value.trim()) add(input.value.trim())
  input.value = ''
}
</script>
</body>
</html>
""".trimIndent()
