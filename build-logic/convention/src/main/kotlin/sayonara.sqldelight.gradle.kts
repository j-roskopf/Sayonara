plugins {
    id("app.cash.sqldelight")
}

sqldelight {
    databases {
        create("SayonaraServerDatabase") {
            packageName.set("com.sayonara.app.db")
            generateAsync.set(true)
        }
    }
}
