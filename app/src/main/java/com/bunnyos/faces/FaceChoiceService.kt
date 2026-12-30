package com.bunnyos.faces

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import com.bunnyos.Accent
import com.bunnyos.MainActivity

/**
 * Tells the bunnyOS watch face which look was chosen in the app, and the system colour and the Friend to draw it with. A Watch Face Format face has no code and cannot read
 * app data, but it can draw by the number in a complication, so the choice travels as a ranged value to a hidden,
 * full-size slot (tools/generate-face-choice.py), the colour as the end of its range and the Friend as its start. It is sent only when one of
 * them changes; there is no polling. Until a look is chosen in the app the value is 0 and the picker's look shows.
 */
class FaceChoiceService : ComplicationDataSourceService() {
    override fun onComplicationActivated(complicationInstanceId: Int, type: ComplicationType) {
        FaceChoiceStore(this).active = true
    }

    override fun onComplicationDeactivated(complicationInstanceId: Int) {
        FaceChoiceStore(this).active = false
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        Accent.load(this)
        return if (type == ComplicationType.RANGED_VALUE) data(FaceChoiceStore(this).sent) else null
    }

    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        Accent.load(this) // the system may start the app for this alone
        val store = FaceChoiceStore(this)
        store.active = true
        listener.onComplicationData(if (request.complicationType == ComplicationType.RANGED_VALUE) data(store.sent) else null)
    }

    private fun data(look: Int): ComplicationData {
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val name = PlainComplicationText.Builder("bunnyOS").build()
        return RangedValueComplicationData.Builder(look.toFloat(), FaceFriend.number(this).toFloat(), (FaceColours.BASE + FaceColours.current).toFloat(), name)
            .setText(name)
            .setTapAction(open)
            .build()
    }

    companion object {
        fun send(context: Context) {
            ComplicationDataSourceUpdateRequester
                .create(context.applicationContext, ComponentName(context, FaceChoiceService::class.java))
                .requestUpdateAll()
        }
    }
}
