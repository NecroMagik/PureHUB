package com.necromagik.purehub.core

import android.os.Build

data class PureEnvironment(val sdk: Int, val manufacturer: String, val model: String) {
    companion object {
        fun current() = PureEnvironment(Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.MODEL)
    }
}
