package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor

/** A web page's own pages written straight into a file, without the phone's print screen. (In Android's package on purpose: the two answers can only be made from inside it.) */
object PrintInto {
    fun file(a: PrintDocumentAdapter, how: PrintAttributes, to: ParcelFileDescriptor, done: (Boolean) -> Unit) {
        a.onStart()
        a.onLayout(null, how, CancellationSignal(), object : PrintDocumentAdapter.LayoutResultCallback() {
            override fun onLayoutFinished(i: PrintDocumentInfo?, changed: Boolean) = a.onWrite(arrayOf(PageRange.ALL_PAGES), to, CancellationSignal(), object : PrintDocumentAdapter.WriteResultCallback() {
                override fun onWriteFinished(p: Array<out PageRange>?) { a.onFinish(); done(!p.isNullOrEmpty()) }
                override fun onWriteFailed(e: CharSequence?) { a.onFinish(); done(false) }
                override fun onWriteCancelled() { a.onFinish(); done(false) }
            })
            override fun onLayoutFailed(e: CharSequence?) { a.onFinish(); done(false) }
            override fun onLayoutCancelled() { a.onFinish(); done(false) }
        }, null)
    }
}
