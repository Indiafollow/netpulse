package com.netpulse.scanner.network

import com.netpulse.scanner.data.DeviceCategory
import com.netpulse.scanner.data.OpenPort

object VendorDatabase {
    // Curated offline OUI prefix table (first 6 hex chars, uppercase) focusing on Indian home routers/ONTs, phones, PCs, TVs, CCTV & IoT
    private val ouiMap: Map<String, String> = mapOf(
        // Apple
        "000393" to "Apple", "000A95" to "Apple", "0016CB" to "Apple", "001EC2" to "Apple",
        "002500" to "Apple", "040CCE" to "Apple", "149877" to "Apple", "1C36BB" to "Apple",
        "28CFE9" to "Apple", "3C0630" to "Apple", "40B395" to "Apple", "5C969D" to "Apple",
        "68AB1E" to "Apple", "70DE E2".replace(" ", "") to "Apple", "80E650" to "Apple",
        "A483E7" to "Apple", "ACBC32" to "Apple", "B8E856" to "Apple", "D0817A" to "Apple",
        "F01898" to "Apple", "F4F15A" to "Apple", "FCFC48" to "Apple",

        // Samsung
        "001599" to "Samsung", "00166B" to "Samsung", "002637" to "Samsung", "14F42A" to "Samsung",
        "244B03" to "Samsung", "3423BA" to "Samsung", "40163B" to "Samsung", "5001BB" to "Samsung",
        "5C0A5B" to "Samsung", "6C8336" to "Samsung", "78471D" to "Samsung", "8C71F8" to "Samsung",
        "A0821F" to "Samsung", "B43A28" to "Samsung", "C819F7" to "Samsung", "D022BE" to "Samsung",
        "E47CF9" to "Samsung", "F47B5E" to "Samsung",

        // Xiaomi / Redmi / POCO
        "009EC8" to "Xiaomi", "04CF8C" to "Xiaomi", "0C1DAF" to "Xiaomi", "14F65A" to "Xiaomi",
        "286C07" to "Xiaomi", "3480B3" to "Xiaomi", "38A4ED" to "Xiaomi", "50642B" to "Xiaomi",
        "584498" to "Xiaomi", "640980" to "Xiaomi", "742344" to "Xiaomi", "7C1DD9" to "Xiaomi",
        "8CFDBE" to "Xiaomi", "9C99A0" to "Xiaomi", "A45046" to "Xiaomi", "B0E235" to "Xiaomi",
        "C40BCB" to "Xiaomi", "D4970B" to "Xiaomi", "F0B429" to "Xiaomi", "F48B32" to "Xiaomi",

        // OnePlus / Oppo / Realme / Vivo
        "00037F" to "OnePlus", "64A2F9" to "OnePlus", "94652D" to "OnePlus", "C0EEFB" to "OnePlus",
        "A87D12" to "Oppo", "BC428C" to "Oppo", "D85B2A" to "Oppo", "F409D8" to "Oppo",
        "1077B1" to "Vivo", "2C4053" to "Vivo", "68E7C2" to "Vivo", "C825E1" to "Vivo",
        "44C306" to "Realme", "9C5CF9" to "Realme",

        // Google / Nest / Chromecast
        "001A11" to "Google", "18D6C7" to "Google", "3C5AB4" to "Google", "546009" to "Google",
        "6C2F2C" to "Google", "A47733" to "Google", "D86C63" to "Google", "F4F5D8" to "Google",

        // TP-Link / Tapo / Mercusys
        "002719" to "TP-Link", "10FEED" to "TP-Link", "14CC20" to "TP-Link", "18A6F7" to "TP-Link",
        "1C3BF3" to "TP-Link", "30B5C2" to "TP-Link", "50C7BF" to "TP-Link", "54C80F" to "TP-Link",
        "60E327" to "TP-Link", "74DA38" to "TP-Link", "8416F9" to "TP-Link", "98DA C4".replace(" ", "") to "TP-Link",
        "A0F3C1" to "TP-Link", "B04E26" to "TP-Link", "C04A00" to "TP-Link", "C4E984" to "TP-Link",
        "D807B6" to "TP-Link", "E894F6" to "TP-Link", "F4EC38" to "TP-Link",

        // D-Link / Tenda / Netgear / ASUS / Linksys
        "00055D" to "D-Link", "001CF0" to "D-Link", "14D64D" to "D-Link", "1C7EE5" to "D-Link",
        "28107B" to "D-Link", "B8A386" to "D-Link", "C8BE19" to "D-Link",
        "00B00C" to "Tenda", "C83A35" to "Tenda", "CC2D21" to "Tenda", "D83214" to "Tenda",
        "00095B" to "Netgear", "204E7F" to "Netgear", "28C68E" to "Netgear", "A021B7" to "Netgear",
        "04D4C4" to "ASUS", "08606E" to "ASUS", "10C37B" to "ASUS", "2C56DC" to "ASUS",
        "000625" to "Linksys", "20AA4B" to "Linksys",

        // Indian Fiber / Cable ONT & ISP Router Brands (Syrotech, Netlink, Huawei, ZTE, Nokia, Digisol, MikroTik, Ubiquiti)
        "000C42" to "MikroTik", "18FD74" to "MikroTik", "488F5A" to "MikroTik", "64D154" to "MikroTik",
        "B869F4" to "MikroTik", "CC2DE0" to "MikroTik", "DC2C6E" to "MikroTik",
        "00156D" to "Ubiquiti", "0418D6" to "Ubiquiti", "18E829" to "Ubiquiti", "24A43C" to "Ubiquiti",
        "44D9E7" to "Ubiquiti", "788A20" to "Ubiquiti", "F09FC2" to "Ubiquiti",
        "001882" to "Huawei", "00259E" to "Huawei", "283152" to "Huawei", "4846FB" to "Huawei",
        "707BE8" to "Huawei", "8853D4" to "Huawei", "E0247F" to "Huawei", "F898B9" to "Huawei",
        "0019C6" to "ZTE", "2C957F" to "ZTE", "34E0CF" to "ZTE", "54098D" to "ZTE",
        "74A78E" to "ZTE", "9C28EF" to "ZTE", "B41C30" to "ZTE", "D07AB5" to "ZTE",
        "00016C" to "Nokia", "04A222" to "Nokia", "20C047" to "Nokia", "689E0B" to "Nokia",
        "983571" to "Nokia", "C0D391" to "Nokia",
        "E01D3B" to "Syrotech", "A42940" to "Syrotech", "741575" to "Netlink", "B82410" to "Netlink",
        "001D7E" to "Cisco", "001E13" to "Cisco", "002290" to "Cisco",

        // Cameras / CCTV (Hikvision, Dahua, CP Plus, EZVIZ)
        "1012FB" to "Hikvision", "2857BE" to "Hikvision", "4419B6" to "Hikvision", "4CBD8F" to "Hikvision",
        "54C415" to "Hikvision", "8C E748".replace(" ", "") to "Hikvision", "BCAD28" to "Hikvision",
        "14A78B" to "Dahua", "3C EF8C".replace(" ", "") to "Dahua", "9002A9" to "Dahua", "E0508B" to "Dahua",
        "C4D655" to "EZVIZ", "686725" to "CP Plus",

        // IoT / ESP / Tuya / Raspberry Pi / Arduino
        "18FE34" to "Espressif IoT", "240AC4" to "Espressif IoT", "30AEA4" to "Espressif IoT",
        "3C71BF" to "Espressif IoT", "40F520" to "Espressif IoT", "7C9EBD" to "Espressif IoT",
        "84CCA8" to "Espressif IoT", "A4CF12" to "Espressif IoT", "BCFF4D" to "Espressif IoT",
        "B827EB" to "Raspberry Pi", "DCA632" to "Raspberry Pi", "E45F01" to "Raspberry Pi",
        "28CD C1".replace(" ", "") to "Raspberry Pi",
        "10D561" to "Tuya Smart", "508A06" to "Tuya Smart", "D81F12" to "Tuya Smart",

        // PC / Laptop / Intel / Realtek / Dell / HP / Lenovo
        "001422" to "Dell", "18A99B" to "Dell", "24B6FD" to "Dell", "F8B156" to "Dell",
        "001B78" to "HP", "18A905" to "HP", "3C4A92" to "HP", "B499BA" to "HP",
        "0012FE" to "Lenovo", "28D244" to "Lenovo", "54EE75" to "Lenovo", "F0DEF1" to "Lenovo",
        "001B21" to "Intel", "34E6AD" to "Intel", "6805CA" to "Intel", "A434D9" to "Intel",
        "00E04C" to "Realtek", "5404A6" to "Realtek",

        // Amazon / Fire TV / Echo
        "00FC8B" to "Amazon", "0C47C9" to "Amazon", "34D270" to "Amazon", "44650D" to "Amazon",
        "6837E9" to "Amazon", "74C246" to "Amazon", "84D6D0" to "Amazon", "FC65DE" to "Amazon",

        // TVs / Consoles / Printers
        "001E75" to "LG", "10683F" to "LG", "388C50" to "LG", "A823FE" to "LG",
        "001D0D" to "Sony", "045D4B" to "Sony", "30F9ED" to "Sony", "AC9B0A" to "Sony",
        "0017AB" to "Nintendo", "7CBB8A" to "Nintendo",
        "0012FB" to "Canon", "180C77" to "Canon", "0026AB" to "Epson", "9CEBE8" to "Brother"
    )

    fun lookupVendor(mac: String?): String? {
        if (mac.isNullOrBlank()) return null
        val cleaned = mac.uppercase().replace(":", "").replace("-", "").replace(".", "")
        if (cleaned.length < 6) return null
        ouiMap[cleaned.substring(0, 6)]?.let { return it }
        return null
    }

    fun inferVendorFromText(vararg texts: String?): String? {
        val combined = texts.filterNotNull().joinToString(" ").lowercase()
        if (combined.isBlank()) return null
        val keywords = listOf(
            "syrotech" to "Syrotech",
            "netlink" to "Netlink",
            "optilink" to "Optilink",
            "digisol" to "Digisol",
            "tp-link" to "TP-Link",
            "tplink" to "TP-Link",
            "archer" to "TP-Link",
            "tapo" to "TP-Link Tapo",
            "mercusys" to "Mercusys",
            "d-link" to "D-Link",
            "dlink" to "D-Link",
            "tenda" to "Tenda",
            "netgear" to "Netgear",
            "mikrotik" to "MikroTik",
            "routeros" to "MikroTik",
            "ubiquiti" to "Ubiquiti",
            "unifi" to "Ubiquiti",
            "openwrt" to "OpenWrt",
            "huawei" to "Huawei",
            "zte" to "ZTE",
            "nokia" to "Nokia",
            "jiofiber" to "JioFiber",
            "airtel" to "Airtel",
            "hikvision" to "Hikvision",
            "dahua" to "Dahua",
            "cp plus" to "CP Plus",
            "cpplus" to "CP Plus",
            "ezviz" to "EZVIZ",
            "apple" to "Apple",
            "iphone" to "Apple",
            "ipad" to "Apple",
            "macbook" to "Apple",
            "imac" to "Apple",
            "airplay" to "Apple",
            "samsung" to "Samsung",
            "galaxy" to "Samsung",
            "xiaomi" to "Xiaomi",
            "redmi" to "Xiaomi",
            "poco" to "Xiaomi POCO",
            "oneplus" to "OnePlus",
            "realme" to "Realme",
            "oppo" to "Oppo",
            "vivo" to "Vivo",
            "motorola" to "Motorola",
            "nothing" to "Nothing",
            "pixel" to "Google",
            "chromecast" to "Google",
            "google" to "Google",
            "firetv" to "Amazon",
            "fire tv" to "Amazon",
            "echo" to "Amazon",
            "alexa" to "Amazon",
            "amazon" to "Amazon",
            "sony" to "Sony",
            "bravia" to "Sony",
            "playstation" to "Sony",
            "lg " to "LG",
            "webos" to "LG",
            "xbox" to "Microsoft",
            "windows" to "Microsoft",
            "desktop-" to "Microsoft",
            "hp " to "HP",
            "laserjet" to "HP",
            "epson" to "Epson",
            "canon" to "Canon",
            "brother" to "Brother",
            "raspberry" to "Raspberry Pi",
            "synology" to "Synology",
            "espressif" to "Espressif IoT",
            "esp32" to "Espressif IoT",
            "esp8266" to "Espressif IoT",
            "tuya" to "Tuya Smart",
            "wipro" to "Wipro Smart"
        )
        return keywords.firstOrNull { (k, _) -> combined.contains(k) }?.second
    }

    fun classifyDevice(
        isGateway: Boolean,
        vendor: String?,
        hostname: String?,
        mdnsName: String?,
        ssdpName: String?,
        ssdpModel: String?,
        netbiosName: String?,
        httpTitle: String?,
        httpServer: String?,
        openPorts: List<OpenPort>,
        services: List<String>
    ): DeviceCategory {
        if (isGateway) return DeviceCategory.ROUTER

        val text = listOfNotNull(
            vendor, hostname, mdnsName, ssdpName, ssdpModel, netbiosName, httpTitle, httpServer,
            services.joinToString(" ")
        ).joinToString(" ").lowercase()

        val ports = openPorts.map { it.port }.toSet()

        return when {
            // Router / AP / ONT
            listOf("router", "gateway", "ont", "gpon", "epon", "mikrotik", "routeros", "openwrt", "unifi", "syrotech", "netlink", "optilink", "tp-link archer", "tenda", "d-link").any { text.contains(it) } ||
                8291 in ports || 7547 in ports -> DeviceCategory.ROUTER

            // IP Camera / CCTV
            listOf("camera", "ipcam", "cctv", "dvr", "nvr", "hikvision", "dahua", "cp plus", "ezviz", "tapo c", "webcam").any { text.contains(it) } ||
                554 in ports || 37777 in ports -> DeviceCategory.CAMERA

            // Printer
            listOf("printer", "laserjet", "deskjet", "officejet", "epson", "canon", "brother", "_ipp", "_printer").any { text.contains(it) } ||
                9100 in ports || 631 in ports || 515 in ports -> DeviceCategory.PRINTER

            // Smart TV / Streaming
            listOf("tv", "bravia", "webos", "chromecast", "googlecast", "firetv", "fire tv", "androidtv", "roku", "shield", "mi box", "appletv", "airplay").any { text.contains(it) } ||
                8008 in ports || 8009 in ports || 32400 in ports -> DeviceCategory.SMART_TV

            // Game Console
            listOf("playstation", "ps4", "ps5", "xbox", "nintendo", "switch").any { text.contains(it) } -> DeviceCategory.CONSOLE

            // Speaker / Audio
            listOf("echo", "alexa", "speaker", "sonos", "homepod", "soundbar", "bose", "jbl", "_spotify", "_raop").any { text.contains(it) } -> DeviceCategory.SPEAKER

            // Tablet
            listOf("ipad", "tablet", "tab-", "galaxy tab").any { text.contains(it) } -> DeviceCategory.TABLET

            // Phone
            listOf("iphone", "android", "galaxy", "pixel", "redmi", "xiaomi", "poco", "oneplus", "realme", "oppo", "vivo", "motorola", "nothing").any { text.contains(it) } ||
                62078 in ports -> DeviceCategory.PHONE

            // NAS / Server
            listOf("synology", "qnap", "truenas", "freenas", "proxmox", "raspberry", "homeassistant", "server", "nas", "ubuntu", "debian").any { text.contains(it) } ||
                8123 in ports || 5001 in ports || 2049 in ports -> DeviceCategory.NAS_SERVER

            // PC / Laptop
            listOf("desktop-", "laptop-", "macbook", "imac", "windows", "thinkpad", "dell", "lenovo", "hp-", "asus", "workstation", "_smb").any { text.contains(it) } ||
                3389 in ports || 445 in ports || 139 in ports || 5900 in ports || 548 in ports -> DeviceCategory.LAPTOP_PC

            // Smart Home / IoT
            listOf("tuya", "esp", "espressif", "smart", "plug", "bulb", "strip", "sensor", "switch", "wipro", "syska", "mqtt", "nest", "zigbee").any { text.contains(it) } ||
                6668 in ports || 1883 in ports || 8883 in ports -> DeviceCategory.IOT

            // Fallback based on SSH or Web
            22 in ports -> DeviceCategory.NAS_SERVER
            else -> DeviceCategory.UNKNOWN
        }
    }
}
