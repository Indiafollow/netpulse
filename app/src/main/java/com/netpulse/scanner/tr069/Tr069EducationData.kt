package com.netpulse.scanner.tr069

object Tr069EducationData {
    val topics: List<Tr069EducationTopic> = listOf(
        Tr069EducationTopic(
            id = "cwmp",
            title = "What is CWMP (TR-069)?",
            summary = "CPE WAN Management Protocol — Broadband Forum standard for remote device management.",
            details = "TR-069 defines CWMP, an HTTP/HTTPS + SOAP-based protocol that lets an ISP's management server communicate with customer devices (routers, ONTs, and set-top boxes) for setup, monitoring, and support."
        ),
        Tr069EducationTopic(
            id = "acs",
            title = "What does an ACS server do?",
            summary = "Auto Configuration Server — the central management system run by your ISP.",
            details = "The ACS stores device profiles, pushes approved service settings (like VoIP/IPTV parameters), schedules firmware updates, and collects health metrics when authorized devices connect back to it."
        ),
        Tr069EducationTopic(
            id = "cpe",
            title = "What is a CPE device?",
            summary = "Customer Premises Equipment — hardware installed at your home or office.",
            details = "Examples include fiber ONTs, Wi-Fi routers, cable modems, IP phones, and ISP set-top boxes (like SetTopBox devices). Each CPE talks to its assigned ACS if TR-069 is enabled in firmware."
        ),
        Tr069EducationTopic(
            id = "isp_mgmt",
            title = "How ISP remote management works",
            summary = "Session-based check-ins initiated by the device + authenticated connection requests.",
            details = "Normally the CPE initiates an HTTPS/HTTP 'Inform' session to the ACS periodically (or on boot). TCP port 7547 is often kept open locally as a Connection Request endpoint so the ACS can ask the device to check in sooner."
        ),
        Tr069EducationTopic(
            id = "provisioning",
            title = "What does device provisioning mean?",
            summary = "Automatic setup when a device first connects to an ISP network.",
            details = "Provisioning applies baseline ISP configurations (VLAN IDs, DNS, voice lines, IPTV parameters) without manual user setup. NetPulse never triggers or alters provisioning."
        ),
        Tr069EducationTopic(
            id = "firmware",
            title = "How firmware management works",
            summary = "Controlled rollout of security patches and software updates.",
            details = "Through TR-069, an ISP can instruct managed CPE hardware to download signed firmware images and reboot during maintenance windows. Keeping firmware updated is one of the best defenses against known flaws."
        ),
        Tr069EducationTopic(
            id = "diagnostics",
            title = "How remote diagnostics work",
            summary = "ISP-triggered connectivity checks for customer troubleshooting.",
            details = "Authorized ACS servers can request read-only ping, traceroute, or signal-strength reports from a CPE to diagnose line problems remotely. NetPulse performs only local read-only checks from your phone."
        )
    )
}
