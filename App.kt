package com.smartgallery.finder

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.smartgallery.finder.clip.ClipEngine
import com.smartgallery.finder.data.AppDb
import com.smartgallery.finder.data.Prefs

class App : Application() {
    lateinit var db: AppDb
    lateinit var prefs: Prefs
    val clip by lazy { ClipEngine(this) }

    override fun onCreate() {
        super.onCreate()
        db = Room.databaseBuilder(this, AppDb::class.java, "index.db")
            .fallbackToDestructiveMigration().build()
        prefs = Prefs(this)
    }
}

val Context.app: App get() = applicationContext as App
