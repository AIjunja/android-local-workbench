package dev.mobileworkbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
fun LocalActions(vm: PocketModel, dir: File) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
        Section(dir.name)
        TaskRow(Icons.Rounded.Code,"개발 도구","Python, Node.js, Git과 로컬 웹 서버") { vm.go(Page.RUNTIME) }
        TaskRow(Icons.Rounded.PlayCircle,"웹앱 미리보기","이 기기에서 결과 확인") { vm.openPreview() }
        TaskRow(Icons.Rounded.AutoAwesomeMotion,"스킬","반복할 작업의 지시문 검토") { vm.go(Page.SKILLS) }
        if(vm.draft.trimStart().startsWith('/')) {
            val detail=remember(dir,vm.draft) {
                runCatching { vm.work.expandSkill(dir,vm.draft) }
                    .getOrElse { "검토한 스킬이 있는지 확인해 주세요." }
            }
            Section("지시문 미리보기")
            SelectionContainer { Text(detail,Modifier.padding(20.dp)) }
        }
        Section("기기에서 실행")
        TaskRow(Icons.Rounded.TouchApp,"휴대폰 제어","계산기 곱셈과 선택한 파일 분류") { vm.openPhone("") }
        TaskRow(Icons.Rounded.Hub,"MCP 도구","연결한 서버와 권한 확인") { vm.go(Page.MCP) }
        TaskRow(Icons.Rounded.History,"실행 기록","작업과 승인 내역 확인") { vm.go(Page.AUDIT) }
        Info("이 빌드는 외부 AI를 호출하지 않아요. 패키지 설치와 외부 서버 연결에는 인터넷이 필요해요.")
    }
}
