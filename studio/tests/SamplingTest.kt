package dev.nulldori.eamemu.studio

fun main() {
    for ((size, expected) in listOf(1 to 1, 1080 to 1, 2048 to 1, 2049 to 2,
            4032 to 2, 4096 to 2, 4097 to 4, 8192 to 4, 12000 to 8)) {
        check(sampleSize(size, 1) == expected)
        check(sampleSize(1, size) == expected)
    }
    println("18 sampling checks passed")
}
