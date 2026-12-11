package com.bunnyos

import android.app.PendingIntent
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import java.time.LocalDate

class LittleNotesComplicationService : ComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        if (type != ComplicationType.LONG_TEXT) return null
        return noteData(Affirmation("I can go at my own pace.", "My own pace")).build()
    }

    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        if (request.complicationType != ComplicationType.LONG_TEXT) {
            listener.onComplicationData(null)
            return
        }
        val openNotes = Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_LITTLE_NOTES)
        val tapAction = PendingIntent.getActivity(this, 0, openNotes, PendingIntent.FLAG_IMMUTABLE)
        listener.onComplicationData(
            noteData(Affirmations.forDay(LocalDate.now())).setTapAction(tapAction).build()
        )
    }

    private fun noteData(note: Affirmation) = LongTextComplicationData.Builder(
        PlainComplicationText.Builder(note.glance).build(),
        PlainComplicationText.Builder(note.words).build()
    )
}
