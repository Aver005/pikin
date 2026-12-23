package ru.kiviuly.pikin.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.PairResult
import ru.kiviuly.pikin.pc.Computer
import ru.kiviuly.pikin.send.Reason
import ru.kiviuly.pikin.send.Sending

private class Action(val label: String, val run: () -> Unit)

@Composable
fun OfflineNotice(notice: Notice.Offline, onRetry: () -> Unit, onSend: (Computer) -> Unit, onClose: () -> Unit) = Ask(
    title = "${notice.computer.name} не отвечает",
    text = when (notice.other) {
        null -> "Проверь, что комп включён, Pikin на нём запущен и телефон в той же сети."
        else -> "${notice.other.name} на связи. Отправить туда?"
    },
    main = notice.other?.let { Action("Отправить туда") { onSend(it) } } ?: Action("Ещё раз", onRetry),
    // С сервером выключенный комп не беда: посылка его дождётся.
    other = if (notice.computer.relay != null) Action("Пусть дождётся") { onSend(notice.computer) } else Action("Не сейчас", onClose),
    onClose = onClose,
)

@Composable
fun ForgottenNotice(computer: Computer, onScan: () -> Unit, onClose: () -> Unit) =
    Ask("${computer.name} не узнал телефон", "Подключи его заново по коду с экрана.", Action("Снять код", onScan), Action("Не сейчас", onClose), onClose)

@Composable
fun PairingNotice(result: PairResult?, onScan: () -> Unit, onClose: () -> Unit) = when (result) {
    null -> AlertDialog(onClose, {}, title = { Title("Подключаюсь…") }, text = { CircularProgressIndicator(color = Look.Amber) })
    PairResult.Paired -> Ask("Комп подключён", "Выбирай фото и отправляй.", Action("Хорошо", onClose), null, onClose)
    PairResult.OldCode -> Ask("Код не подошёл", "Он живёт пять минут. Открой на компе новый и сними ещё раз.", Action("Снять код", onScan), Action("Не сейчас", onClose), onClose)
    PairResult.NotFound -> Ask(
        "Комп не нашёлся",
        "Телефон и комп должны быть в одной сети. Если Windows спрашивала про доступ для Pikin, разреши его.",
        Action("Снять код", onScan), Action("Не сейчас", onClose), onClose,
    )
}

@Composable
fun StuckNotice(stuck: Sending.Stuck, left: Int, onRetry: () -> Unit, onSkip: () -> Unit, onScan: () -> Unit, onDrop: () -> Unit) {
    val drop = Action("Отменить отправку", onDrop)
    when (stuck.reason) {
        Reason.Silent -> Ask("${stuck.computer} пропал", "Осталось отправить: $left. Продолжу с того же места.", Action("Продолжить", onRetry), drop, onClose = {})
        Reason.Stranger -> Ask("${stuck.computer} не узнал телефон", "Подключи его заново по коду с экрана.", Action("Снять код", onScan), drop, onClose = {})
        Reason.RelayFull -> Ask("На сервере нет места", "Освободится, когда комп заберёт прежние файлы. Дома отправится и так.", Action("Продолжить", onRetry), drop, onClose = {})
        Reason.TooBig -> Ask("Файл велик для сервера", "Его можно отправить дома, по Wi-Fi. Остальные пошлю сейчас.", Action("Пропустить его", onSkip), drop, onClose = {})
        Reason.DiskFull -> Ask("На компе не записалось", "Похоже, кончилось место. Освободи его и продолжи.", Action("Продолжить", onRetry), drop, onClose = {})
    }
}

@Composable
private fun Ask(title: String, text: String, main: Action, other: Action?, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Title(title) },
    text = { Text(text, color = Look.Dim) },
    confirmButton = { TextButton(main.run) { Text(main.label, color = Look.Amber, fontWeight = FontWeight.SemiBold) } },
    dismissButton = other?.let { { TextButton(it.run) { Text(it.label, color = Look.Dim) } } },
)

@Composable
private fun Title(text: String) = Text(text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
