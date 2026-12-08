package app.makhzan.receipts

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import makhzan.data.SqlDelightDb
import makhzan.db.MakhzanDb

class MakhzanApp : Application() {
    internal val driver: SqlDriver by lazy {
        AndroidSqliteDriver(MakhzanDb.Schema, this, "makhzan.db", callback = object : AndroidSqliteDriver.Callback(MakhzanDb.Schema) {
            // القيدان لازمان لحماية السجل (انظر ARCHITECTURE.md)
            override fun onConfigure(db: SupportSQLiteDatabase) { super.onConfigure(db); db.setForeignKeyConstraintsEnabled(true) }
            override fun onOpen(db: SupportSQLiteDatabase) { super.onOpen(db); db.execSQL("PRAGMA recursive_triggers=ON") }
        })
    }

    /** يُغلق قبل استبدال ملف القاعدة عند الاستعادة. بعدها يُعاد تشغيل التطبيق. */
    fun closeDatabase() { runCatching { driver.close() } }

    val env: AppEnv by lazy { AppEnv(this, SqlDelightDb(driver)) }
}
