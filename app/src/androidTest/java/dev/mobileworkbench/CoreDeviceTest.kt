package dev.mobileworkbench

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class CoreDeviceTest {
    @Test fun protectedHistorySurvivesReopen() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "qa-"+UUID.randomUUID()+".db"
        val ctx=object:ContextWrapper(app) {
            override fun getDatabasePath(name:String):File = app.getDatabasePath(dbName)
            override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?):SQLiteDatabase =
                app.openOrCreateDatabase(dbName,mode,factory)
            override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?, handler:android.database.DatabaseErrorHandler?):SQLiteDatabase =
                app.openOrCreateDatabase(dbName,mode,factory,handler)
        }
        val marker="QA_UNIQUE_TEXT_"+UUID.randomUUID()
        val record=Conversation(project="실행 확인",remote=UUID.randomUUID().toString(),messages=listOf(Line("user",marker)),state="완료")
        ConversationStore(ctx).use { it.save(record); it.log(Record("테스트","password=dummy",System.currentTimeMillis())) }
        val actual=ctx.getDatabasePath(dbName)
        assertTrue(actual.isFile)
        assertFalse(actual.readBytes().decodeToString().contains(marker))
        ConversationStore(ctx).use {
            assertEquals(record,it.chats().first())
            assertFalse(it.records().first().detail.contains("dummy"))
        }
    }
    @Test fun previewPolicy(){
        val base=Uri.parse("http://127.0.0.1:34012/temporary/")
        assertTrue(allowedResource(Uri.parse(base.toString()+"index.html"),base))
        assertFalse(allowedResource(Uri.parse("https://example.org/"),base))
        assertFalse(allowedResource(Uri.parse("http://127.0.0.1:5000/temporary/"),base))
        assertFalse(allowedResource(Uri.parse("file:///etc/hosts"),base))
        assertFalse(allowedResource(Uri.parse(base.toString()+"%2e%2e/path"),base))
    }
}
