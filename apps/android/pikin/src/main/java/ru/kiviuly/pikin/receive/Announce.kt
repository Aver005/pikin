package ru.kiviuly.pikin.receive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import ru.kiviuly.pikin.CopyActivity
import ru.kiviuly.pikin.GalleryActivity
import ru.kiviuly.pikin.R
import ru.kiviuly.pikin.ui.putInClipboard

private const val CHANNEL = "pikin-arrived"
/** Больше система между экранами не передаёт. Целиком текст уже в буфере. */
private const val LONGEST = 100_000

/** Говорит, что прилетело. Одиночный текст сразу кладёт в буфер, как комп кладёт одиночное фото. */
fun Context.announce(arrived: List<Arrival>) {
    val single = arrived.singleOrNull()
    if (single is Arrival.Text) putInClipboard(single.text)
    val notices = getSystemService(NotificationManager::class.java)
    notices.createNotificationChannel(NotificationChannel(CHANNEL, "Прилетело с компа", NotificationManager.IMPORTANCE_DEFAULT))
    val tap = when (single) {
        is Arrival.Saved -> Intent(Intent.ACTION_VIEW).setDataAndType(single.uri, single.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Не легло в буфер само — ляжет по нажатию.
        is Arrival.Text -> Intent(this, CopyActivity::class.java).putExtra(CopyActivity.TEXT, single.text.take(LONGEST))
        null -> Intent(this, GalleryActivity::class.java)
    }
    val title = when (single) {
        is Arrival.Text -> "Текст с компа уже в буфере"
        is Arrival.Saved -> single.title
        null -> "С компа прилетело: ${arrived.size}"
    }
    val text = when (single) {
        is Arrival.Text -> single.text
        is Arrival.Saved -> "Прилетело с компа"
        null -> arrived.joinToString { it.title }
    }
    val number = System.currentTimeMillis().toInt()
    val notice = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.pikin_send)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(PendingIntent.getActivity(this, number, tap, PendingIntent.FLAG_IMMUTABLE))
        .setAutoCancel(true)
        .build()
    // Уведомления запретили — файл всё равно на месте, просто молча.
    notices.notify(number, notice)
}
