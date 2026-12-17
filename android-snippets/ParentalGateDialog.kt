package com.mslstudio.common.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/**
 * Track B (유아용 앱) 부모 보호 게이트 (Jetpack Compose)
 * - 외부 링크(개인정보처리방침, 문의), 인앱 결제, 설정 화면 진입 전 반드시 배치
 */
@Composable
fun ParentalGateDialog(
    onPassed: () -> Unit,
    onDismiss: () -> Unit
) {
    val a = remember { Random.nextInt(12, 29) }
    val b = remember { Random.nextInt(4, 15) }
    val expected = a + b
    var answer by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("보호자 확인 (Parents Only)") },
        text = {
            Column {
                Text("계속하려면 아래 계산의 정답을 입력해 주세요.")
                Spacer(modifier = Modifier.height(10.dp))
                Text("$a + $b = ?")
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = answer,
                    onValueChange = {
                        answer = it.filter(Char::isDigit)
                        isError = false
                    },
                    singleLine = true,
                    isError = isError,
                    label = { Text("정답 입력") }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (answer.toIntOrNull() == expected) {
                    onPassed()
                } else {
                    isError = true
                }
            }) {
                Text("확인")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}
