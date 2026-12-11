package ru.redpillcloud.redshift.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** RedShift original outline icons, drawn on a shared 24-unit grid for Android and desktop. */
object AppIcons {
    private fun icon(name: String, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach { path ->
            builder.addPath(pathData = PathParser().parsePathString(path).toNodes(), fill = null,
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        return builder.build()
    }
    val Home: ImageVector by lazy { icon("Home", "M3.5 10.4 L12 3.8 L20.5 10.4 V18.8 Q20.5 20.6 18.7 20.6 H5.3 Q3.5 20.6 3.5 18.8 Z", "M9.1 20.6 V14.4 H14.9 V20.6") }
    val Servers: ImageVector by lazy { icon("Servers", "M5.7 4 H18.3 Q20.5 4 20.5 6.2 V8.2 Q20.5 10.4 18.3 10.4 H5.7 Q3.5 10.4 3.5 8.2 V6.2 Q3.5 4 5.7 4 Z", "M5.7 13.6 H18.3 Q20.5 13.6 20.5 15.8 V17.8 Q20.5 20 18.3 20 H5.7 Q3.5 20 3.5 17.8 V15.8 Q3.5 13.6 5.7 13.6 Z", "M7 7.2 H7.1 M7 16.8 H7.1 M10.4 7.2 H16.7 M10.4 16.8 H16.7") }
    val Public: ImageVector by lazy { icon("Public", "M3.5 12 A8.5 8.5 0 1 0 20.5 12 A8.5 8.5 0 1 0 3.5 12", "M3.8 12 H20.2", "M12 3.5 C16.7 8.1 16.7 15.9 12 20.5 C7.3 15.9 7.3 8.1 12 3.5 Z") }
    val Settings: ImageVector by lazy { icon("Settings", "M4 6.5 H7 M11 6.5 H20 M4 12 H13 M17 12 H20 M4 17.5 H7 M11 17.5 H20", "M7 6.5 A2 2 0 1 0 11 6.5 A2 2 0 1 0 7 6.5", "M13 12 A2 2 0 1 0 17 12 A2 2 0 1 0 13 12", "M7 17.5 A2 2 0 1 0 11 17.5 A2 2 0 1 0 7 17.5") }
    val Person: ImageVector by lazy { icon("Person", "M8.5 8 A3.5 3.5 0 1 0 15.5 8 A3.5 3.5 0 1 0 8.5 8", "M5 19.5 C5.3 16.4 8 14.2 12 14.2 C16 14.2 18.7 16.4 19 19.5 M7 20.5 H17") }
    val Add: ImageVector by lazy { icon("Add", "M9 4 H15 Q20 4 20 9 V15 Q20 20 15 20 H9 Q4 20 4 15 V9 Q4 4 9 4 Z", "M12 8 V16 M8 12 H16") }
    val ArrowForward: ImageVector by lazy { icon("ArrowForward", "M4.5 12 H19.5 M13 5.5 L19.5 12 L13 18.5") }
    val ArrowBack: ImageVector by lazy { icon("ArrowBack", "M19.5 12 H4.5 M11 5.5 L4.5 12 L11 18.5") }
    val Check: ImageVector by lazy { icon("Check", "M4.5 12.5 L9.5 17.5 L19.5 6.5") }
    val ChevronRight: ImageVector by lazy { icon("ChevronRight", "M9 5 L16 12 L9 19") }
    val Cloud: ImageVector by lazy { icon("Cloud", "M7.5 19 H17.5 C19.8 19 21 17.2 21 15 C21 12.8 19.2 11 17 11 H16.6 C15.8 7.3 13.5 5.5 10.5 5.5 C6.8 5.5 4.5 8.4 4.7 11.6 C2.2 12.6 2 15.3 3.2 17.2 C4 18.4 5.5 19 7.5 19 Z") }
    val ContentPaste: ImageVector by lazy { icon("ContentPaste", "M8 5 H6 Q4 5 4 7 V19 Q4 21 6 21 H18 Q20 21 20 19 V7 Q20 5 18 5 H16", "M9 3 H15 V7 H9 Z M8 12 H16 M8 16 H14") }
    val DataUsage: ImageVector by lazy { icon("DataUsage", "M4 19 V16 M9 19 V12 M14 19 V14 M19 19 V7", "M3 12 L8 8 L12 11 L20 4") }
    val Delete: ImageVector by lazy { icon("Delete", "M5 7 H19 M9 7 V4 H15 V7 M7 7 L8 20 H16 L17 7 M10 10 V17 M14 10 V17") }
    val Info: ImageVector by lazy { icon("Info", "M3.5 12 A8.5 8.5 0 1 0 20.5 12 A8.5 8.5 0 1 0 3.5 12", "M12 11 V16 M12 7.5 H12.1") }
    val Lock: ImageVector by lazy { icon("Lock", "M7.5 10 V7.5 A4.5 4.5 0 0 1 16.5 7.5 V10", "M7 10 H17 Q19 10 19 12 V18 Q19 20 17 20 H7 Q5 20 5 18 V12 Q5 10 7 10 Z M12 14 V16") }
    val Logout: ImageVector by lazy { icon("Logout", "M10 4 H6 Q4 4 4 6 V18 Q4 20 6 20 H10", "M11 12 H20 M16 8 L20 12 L16 16") }
    val NetworkPing: ImageVector by lazy { icon("NetworkPing", "M12 11 A1 1 0 1 0 12 13 A1 1 0 1 0 12 11", "M8.6 8.6 A4.8 4.8 0 0 0 8.6 15.4 M15.4 8.6 A4.8 4.8 0 0 1 15.4 15.4", "M5.7 5.7 A9 9 0 0 0 5.7 18.3 M18.3 5.7 A9 9 0 0 1 18.3 18.3") }
    val Notifications: ImageVector by lazy { icon("Notifications", "M6 17 H18 L16.5 14.5 V10 A4.5 4.5 0 0 0 7.5 10 V14.5 Z M10 19 A2 2 0 0 0 14 19") }
    val PowerSettingsNew: ImageVector by lazy { icon("PowerSettingsNew", "M12 3.2 V11.8", "M7.1 5.9 A8 8 0 1 0 16.9 5.9") }
    val Refresh: ImageVector by lazy { icon("Refresh", "M19.2 9 A7.5 7.5 0 0 0 6.2 6.6 L4.5 8.5 M4.5 4.7 V8.5 H8.3", "M4.8 15 A7.5 7.5 0 0 0 17.8 17.4 L19.5 15.5 M19.5 19.3 V15.5 H15.7") }
    val SdStorage: ImageVector by lazy { icon("SdStorage", "M4 6 C4 3.4 20 3.4 20 6 C20 8.6 4 8.6 4 6 Z", "M4 6 V18 C4 20.6 20 20.6 20 18 V6 M4 12 C4 14.6 20 14.6 20 12") }
    val Share: ImageVector by lazy { icon("Share", "M15.5 5 A2.5 2.5 0 1 0 20.5 5 A2.5 2.5 0 1 0 15.5 5", "M3.5 12 A2.5 2.5 0 1 0 8.5 12 A2.5 2.5 0 1 0 3.5 12", "M15.5 19 A2.5 2.5 0 1 0 20.5 19 A2.5 2.5 0 1 0 15.5 19", "M8.2 10.7 L15.8 6.3 M8.2 13.3 L15.8 17.7") }
    val Shield: ImageVector by lazy { icon("Shield", "M12 3 C9.5 5 7.3 5.8 4.8 6 V12.5 C4.8 16.3 7 19 12 21 C17 19 19.2 16.3 19.2 12.5 V6 C16.7 5.8 14.5 5 12 3 Z") }
    val Sort: ImageVector by lazy { icon("Sort", "M4 6 H20 M7 12 H17 M10 18 H14") }
    val Search: ImageVector by lazy { icon("Search", "M4.5 10.8 A6.3 6.3 0 1 0 17.1 10.8 A6.3 6.3 0 1 0 4.5 10.8", "M15.4 15.4 L19.5 19.5") }
    val VerifiedUser: ImageVector by lazy { icon("VerifiedUser", "M12 3 C9.5 5 7.3 5.8 4.8 6 V12.5 C4.8 16.3 7 19 12 21 C17 19 19.2 16.3 19.2 12.5 V6 C16.7 5.8 14.5 5 12 3 Z", "M8.8 12 L11.1 14.3 L15.5 9.7") }
    val ServerPin: ImageVector by lazy { icon("ServerPin", "M19 10 C19 14.7 15.5 18 12 20.5 C8.5 18 5 14.7 5 10 A7 7 0 0 1 19 10 Z", "M9.5 10 A2.5 2.5 0 1 0 14.5 10 A2.5 2.5 0 1 0 9.5 10") }
    val Crown: ImageVector by lazy { icon("Crown", "M3.5 7 L8 10.5 L12 4 L16 10.5 L20.5 7 L18.5 17 H5.5 Z M6 20 H18") }
    val Zap: ImageVector by lazy { icon("Zap", "M13.5 2.8 L5.5 13.2 H11.5 L10.5 21.2 L18.5 10.2 H12.5 Z") }
    val Gauge: ImageVector by lazy { icon("Gauge", "M5 18 A8 8 0 1 1 19 18 M12 14 L16 9 M8 18 H16", "M11 14 A1 1 0 1 0 13 14 A1 1 0 1 0 11 14") }
    val EyeOff: ImageVector by lazy { icon("EyeOff", "M3 12 C5 8 8 6 12 6 C16 6 19 8 21 12 C20.3 13.5 19.3 14.7 18.1 15.6 M15 17.5 C10.4 18.8 5.5 16.7 3 12", "M9.8 9.8 A3.1 3.1 0 0 0 14.2 14.2 M4 4 L20 20") }
    val More: ImageVector by lazy { icon("More", "M5 12 H5.1 M12 12 H12.1 M19 12 H19.1") }
    val ArrowDown: ImageVector by lazy { icon("ArrowDown", "M12 4.5 V19.5 M6 13.5 L12 19.5 L18 13.5") }
    val ArrowUp: ImageVector by lazy { icon("ArrowUp", "M12 19.5 V4.5 M6 10.5 L12 4.5 L18 10.5") }
    val Route: ImageVector by lazy { icon("Route", "M4 18 A2 2 0 1 0 8 18 A2 2 0 1 0 4 18", "M8 18 H17 A3 3 0 0 0 17 12 H7 A3 3 0 0 1 7 6 H16", "M16 6 A2 2 0 1 0 20 6 A2 2 0 1 0 16 6") }
}
