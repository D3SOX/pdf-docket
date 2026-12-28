plugins {
    id("pdfdocket.lib-conventions")
}

android.namespace = "me.d3sox.pdfwallet.barcode"

dependencies {
    implementation(libs.com.github.markusfisch.zxing.cpp)
}
