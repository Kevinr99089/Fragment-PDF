package org.robolectric.shadows

object ThreeButtonPhone {

    fun apply() {
        SystemUi.systemUiForDefaultDisplay()
            .setBehavior(SystemUi.STANDARD_STATUS_BAR, SystemUi.THREE_BUTTON_NAVIGATION)
    }
}
