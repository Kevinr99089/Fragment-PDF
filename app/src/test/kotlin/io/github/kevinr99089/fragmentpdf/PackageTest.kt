package io.github.kevinr99089.fragmentpdf

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class PackageTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val packageManager = context.packageManager
    private val viewer = ComponentName(context, ViewerActivity::class.java)

    @Test
    fun `has no launcher entry`() {
        assertNull(packageManager.getLaunchIntentForPackage(context.packageName))
    }

    @Test
    fun `requests no permission`() {
        val info = packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.isNullOrEmpty())
    }

    @Test
    fun `opens content PDFs`() {
        assertEquals(viewer, resolve("content://files/a.pdf", PDF_MIME_TYPE))
    }

    @Test
    fun `ignores other file types`() {
        assertNull(resolve("content://files/a.png", "image/png"))
    }

    @Test
    @Config(qualifiers = "fr")
    fun `shows its name in French`() = assertEquals("Lecteur Fragment PDF", name())

    @Test
    @Config(qualifiers = "ja")
    fun `shows its name in Japanese`() = assertEquals("Fragment PDF ビューア", name())

    @Test
    @Config(qualifiers = "mt")
    fun `shows its English name in other languages`() = assertEquals("Fragment PDF Viewer", name())

    private fun name() = context.applicationInfo.loadLabel(packageManager).toString()

    private fun resolve(uri: String, type: String): ComponentName? {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(uri), type)
            .setPackage(context.packageName)
        return packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.let { ComponentName(it.packageName, it.name) }
    }
}
