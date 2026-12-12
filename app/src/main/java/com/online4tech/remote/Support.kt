package com.online4tech.remote

/** Builds the shell commands that join / leave the Online4Tech private Tailscale network. */
object Support {
    const val SOCK = "/tmp/tailscaled.sock"

    fun archFor(uname: String): String? = when {
        uname.startsWith("aarch64") || uname.startsWith("arm64") -> "arm64"
        uname.startsWith("arm") -> "arm"
        uname == "mips" || uname.startsWith("mipsel") -> "mipsle"
        uname == "x86_64" -> "amd64"
        else -> null
    }

    fun hostname(prefix: String, receiverName: String): String {
        val clean = receiverName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val p = prefix.lowercase().replace(Regex("[^a-z0-9-]"), "").ifEmpty { "o4t" }
        return if (clean.isEmpty()) p else "$p-$clean".take(60)
    }

    /**
     * One-line shell command. Downloads Tailscale to /tmp (RAM, gone after reboot), starts tailscaled,
     * waits for its socket, then joins the tailnet. Markers use a quote-split trick so the echoed
     * command line itself never matches the result regex.
     */
    fun startCommand(arch: String, s: AppSettings, authKey: String, host: String): String {
        val dir = "tailscale_${s.tsVersion}_$arch"
        val url = "https://pkgs.tailscale.com/stable/$dir.tgz"
        val tun = if (s.userspace) " --tun=userspace-networking" else ""
        val ts = "/tmp/$dir/tailscale --socket=$SOCK"
        return "cd /tmp && rm -f ts.tgz && (wget -qO ts.tgz $url || curl -sLo ts.tgz $url) && tar -xzf ts.tgz && " +
            "(modprobe tun 2>/dev/null; nohup /tmp/$dir/tailscaled --state=/etc/tailscale.state --socket=$SOCK$tun >/tmp/tailscaled.log 2>&1 &) ; " +
            "for i in 1 2 3 4 5 6 7 8 9 10; do [ -S $SOCK ] && break; sleep 1; done; " +
            "$ts up --authkey=$authKey --hostname=$host && echo O4T_IP=$($ts ip -4) || echo O4T_F\"AIL\""
    }

    val stopCommand: String =
        "for d in /tmp/tailscale_*; do [ -x \"\$d/tailscale\" ] && \"\$d/tailscale\" --socket=$SOCK logout; done; " +
            "killall tailscaled 2>/dev/null; rm -rf /tmp/tailscale_* /tmp/ts.tgz $SOCK /tmp/tailscaled.log /etc/tailscale.state; echo O4T_STOP\"PED\""

    val keyMask = Regex("tskey-[A-Za-z0-9-]+")
}
