package kz.beelinekz.beedc.protocol

/** Step-by-step record of transfers for bug reports; the app decides where it is stored. */
object Trace {
    @Volatile
    var sink: (String) -> Unit = {}

    fun log(message: String) = sink(message)
}
