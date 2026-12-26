package dev.nulldori.eamemu.studio

// BitmapFactory treats zero as 1 internally, but zero is not a valid divisor.
fun sampleSize(width: Int, height: Int): Int {
    val longest = maxOf(width, height)
    var sample = 1
    while ((longest - 1) / sample >= 2048) sample *= 2
    return sample
}
