package com.retro.rotary

import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.CallScreeningService.CallResponse
import android.telecom.TelecomManager

/** Android asks this about every incoming call before the phone rings. */
class SpamScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val response = CallResponse.Builder()
        if (callDetails.callDirection == Call.Details.DIRECTION_INCOMING) {
            val number = if (callDetails.handlePresentation == TelecomManager.PRESENTATION_ALLOWED)
                callDetails.handle?.schemeSpecificPart else null
            val reason = try {
                Blocker.decide(this, number)
            } catch (e: Exception) {
                null // never block by accident if something goes wrong
            }
            if (reason != null) {
                response.setDisallowCall(true)
                    .setRejectCall(true)
                    .setSkipNotification(true)
                    .setSkipCallLog(false)
                Blocker.addLog(this, "${Blocker.stamp()}  ·  ${number ?: "Hidden number"}  ·  $reason")
            }
        }
        respondToCall(callDetails, response.build())
    }
}
