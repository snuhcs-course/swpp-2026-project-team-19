package com.zerotoone.bottlemap.ui.customer

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Recent search words (CustomerP18Home.kt) stay on this device: no cloud backup, no device transfer. */
class RecentSearchBackupRulesTest {
    private fun excludes(fileName: String, sectionName: String? = null): Boolean {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/xml/$fileName"))
        val section = if (sectionName == null) doc.documentElement else
            doc.getElementsByTagName(sectionName).item(0)
        requireNotNull(section) { "Missing $sectionName in $fileName" }
        val exclusions = (section as Element).getElementsByTagName("exclude")
        return (0 until exclusions.length).any { index ->
            val element = exclusions.item(index) as Element
            element.getAttribute("domain") == "sharedpref" &&
                element.getAttribute("path") == "bottlemap-search-history.xml"
        }
    }

    @Test fun recentSearchesAreExcludedFromCloudBackupAndDeviceTransfer() {
        assertTrue(excludes("developer_camera_backup_rules.xml"))
        assertTrue(excludes("developer_camera_data_extraction_rules.xml", "cloud-backup"))
        assertTrue(excludes("developer_camera_data_extraction_rules.xml", "device-transfer"))
    }
}
