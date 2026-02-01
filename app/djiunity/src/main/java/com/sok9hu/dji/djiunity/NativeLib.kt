package com.sok9hu.dji.djiunity

class NativeLib {

    /**
     * A native method that is implemented by the 'djiunity' native library,
     * which is packaged with this application.
     */
    external fun stringFromJNI(): String

    companion object {
        // Used to load the 'djiunity' library on application startup.
        init {
            System.loadLibrary("djiunity")
        }
    }
}