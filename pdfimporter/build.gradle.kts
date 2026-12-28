plugins {
    id("pdfdocket.lib-conventions")
}

android.namespace = "me.d3sox.pdfwallet.pdfimporter"

dependencies {
    implementation(project(":pdfdecryptor"))
    implementation(project(":pdfrenderer"))
}