package com.piizxvm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.net.Uri
import android.content.Intent
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.webkit.ConsoleMessage
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.CookieManager
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

private val Bg = Color(0xFF080D18)
private val SurfaceColor = Color(0xFF111A2B)
private val Surface2 = Color(0xFF18243A)
private val Accent = Color(0xFF6C8CFF)
private val Muted = Color(0xFF91A0B8)
private val White = Color(0xFFF4F7FF)
private val Danger = Color(0xFFFF5D68)

private enum class Platform(val label: String, val detail: String, val symbol: String) {
    WINDOWS("Windows", "Desktop Microsoft", "▦"),
    MACOS("macOS", "Desktop Apple", "⌘"),
    LINUX("Linux", "Desktop Linux", "⌁"),
    ANDROID("Android Emulator", "Virtual Android device", "◉")
}

private data class VmSession(val id: Long, val name: String, val platform: Platform, val codespaceName: String = "", val webUrl: String = "")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XvmApp() }
    }
}

@Composable
private fun XvmApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("xvm_sessions", 0) }
    var sessions by remember { mutableStateOf(loadSessions(prefs.getString("items", "[]") ?: "[]")) }
    var showAdd by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf("home") }
    var active by remember { mutableStateOf<VmSession?>(null) }
    var showSessionMenu by remember { mutableStateOf(false) }
    var desktopUrl by remember(active?.id) { mutableStateOf(active?.let { prefs.getString("desktop_${it.id}", "") } ?: "") }
    var githubUser by remember { mutableStateOf(prefs.getString("github_user", null)) }
    var deviceCode by remember { mutableStateOf(TokenVault.pending(context)) }
    var authBusy by remember { mutableStateOf(deviceCode != null) }
    var createBusy by remember { mutableStateOf(false) }
    var autoConnectBusy by remember { mutableStateOf(false) }
    var autoConnectMessage by remember { mutableStateOf("") }
    var readiness by remember { mutableStateOf(listOf(false, false, false)) }
    var deleteBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(deviceCode?.deviceCode) {
        val code = deviceCode ?: return@LaunchedEffect
        authBusy = true
        statusMessage = "Menunggu persetujuan GitHub otomatis…"
        runCatching {
            val pair = GitHubAuth.pollForToken(code)
            val identity = GitHubAuth.identity(pair.first)
            TokenVault.save(context, pair.first, pair.second)
            TokenVault.clearPending(context)
            identity
        }.onSuccess {
            githubUser = it.login
            prefs.edit().putString("github_user", it.login).apply()
            deviceCode = null
            statusMessage = "Login berhasil."
        }.onFailure { error ->
            val message = error.message ?: "Login gagal. Silakan coba lagi."
            statusMessage = message
            if (message.contains("kedaluwarsa", ignoreCase = true) ||
                message.contains("ditolak", ignoreCase = true) ||
                message.contains("Waktu login habis", ignoreCase = true)) {
                TokenVault.clearPending(context)
                deviceCode = null
            }
        }
        authBusy = false
    }

    DisposableEffect(page, active?.id) {
        val activity = context as? Activity
        val previousOrientation = activity?.requestedOrientation
        if (page == "viewer") {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            // Keep Android system bars available so users can switch to Gmail
            // for GitHub verification without force-closing Xvm or losing WebView state.
            @Suppress("DEPRECATION")
            activity?.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            @Suppress("DEPRECATION")
            activity?.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        onDispose {
            if (previousOrientation != null) activity?.requestedOrientation = previousOrientation
        }
    }

    fun persist(next: List<VmSession>) {
        sessions = next
        prefs.edit().putString("items", saveSessions(next)).apply()
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Bg,
            surface = SurfaceColor,
            onBackground = White,
            onSurface = White
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Bg) {
            when (page) {
                "about" -> AboutPage(onBack = { page = "home" })
                "remote" -> RemotePlaceholder(
                    session = active,
                    desktopUrl = desktopUrl,
                    onUrlChange = { desktopUrl = it; active?.let { item -> prefs.edit().putString("desktop_${item.id}", it).apply() } },
                    onBack = { active = null; page = "home" },
                    onMenu = { showSessionMenu = true },
                    onConnect = { page = "viewer" },
                    autoConnectBusy = autoConnectBusy,
                    autoConnectMessage = autoConnectMessage,
                    readiness = readiness,
                    onAutoConnect = {
                        val token = TokenVault.access(context)
                        val codeName = active?.codespaceName.orEmpty()
                        if (token.isNullOrBlank()) autoConnectMessage = "Login GitHub kembali untuk menghubungkan desktop."
                        else if (codeName.isBlank()) autoConnectMessage = "Nama Codespace tidak ditemukan. Buat sesi baru."
                        else if (!autoConnectBusy) {
                            autoConnectBusy = true
                            readiness = listOf(false, false, false)
                            autoConnectMessage = "1/3 · Memverifikasi akses GitHub…"
                            scope.launch {
                                try {
                                    val stateResult = GitHubAuth.codespaceState(token, codeName)
                                    readiness = listOf(true, false, false)
                                    var state = stateResult
                                    if (state.equals("Shutdown", true) || state.equals("Stopped", true)) {
                                        autoConnectMessage = "2/3 · Codespace sedang dinyalakan…"
                                        GitHubAuth.startCodespace(token, codeName)
                                    }
                                    var attempts = 0
                                    while (!state.equals("Available", true) && attempts < 90) {
                                        delay(4000)
                                        state = GitHubAuth.codespaceState(token, codeName)
                                        attempts++
                                        autoConnectMessage = "2/3 · Status Codespace: $state (percobaan $attempts/90)"
                                    }
                                    if (!state.equals("Available", true)) {
                                        throw IllegalStateException("Codespace belum aktif (status: $state). Pemeriksaan dihentikan setelah 6 menit.")
                                    }
                                    readiness = listOf(true, true, false)
                                    autoConnectMessage = "3/3 · Menyiapkan alamat desktop…"
                                    val found = GitHubAuth.codespacePortUrl(token, codeName)
                                    require(found.startsWith("https://") && found.contains(".app.github.dev/")) {
                                        "Alamat desktop GitHub tidak valid."
                                    }
                                    desktopUrl = found
                                    active?.let { item -> prefs.edit().putString("desktop_" + item.id, found).apply() }
                                    // A direct HTTP probe cannot reuse the authenticated WebView session.
                                    // Keep the port Private and let the WebView perform GitHub sign-in
                                    // and the actual noVNC request in the same cookie context.
                                    readiness = listOf(true, true, true)
                                    autoConnectMessage = "Alamat desktop siap. Tekan Hubungkan Desktop; jika GitHub meminta login, selesaikan sekali di halaman yang terbuka."
                                } catch (error: Exception) {
                                    readiness = readiness.mapIndexed { index, value -> if (index == 2) false else value }
                                    autoConnectMessage = "Pemeriksaan berhenti: " + (error.message ?: "Kesalahan tidak diketahui.")
                                } finally {
                                    autoConnectBusy = false
                                }
                            }
                        }
                    }
                )
                "viewer" -> RemoteDesktopViewer(url = desktopUrl, onBack = { page = "remote" })
                else -> HomePage(
                    sessions = sessions,
                    githubUser = githubUser,
                    statusMessage = statusMessage,
                    onLogin = {
                        if (!authBusy) scope.launch {
                            authBusy = true
                            statusMessage = "Menyiapkan kode login…"
                            runCatching { GitHubAuth.requestDeviceCode() }
                                .onSuccess { code ->
                                    TokenVault.savePending(context, code)
                                    deviceCode = code
                                    statusMessage = "Kode siap. Selesaikan verifikasi di jendela GitHub."
                                }
                                .onFailure {
                                    statusMessage = it.message ?: "Login gagal"
                                    authBusy = false
                                }
                        }
                    },
                    onLogout = { TokenVault.clear(context); prefs.edit().remove("github_user").apply(); githubUser = null; statusMessage = "GitHub terputus." },
                    onAdd = { showAdd = true },
                    onAbout = { page = "about" },
                    onOpen = {
                        active = it
                        page = "remote"
                    }
                )
            }
        }
    }

    if (deviceCode != null) {
        AlertDialog(onDismissRequest = { if (!authBusy) deviceCode = null }, containerColor = Surface2,
            title = { Text("Login GitHub", color = White, fontWeight = FontWeight.Bold) },
            text = { Column { Text("Masukkan kode ini di halaman GitHub. Xvm sedang menunggu persetujuan secara otomatis:", color = Muted); Text(deviceCode!!.userCode, color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold); Text(statusMessage, color = Muted, fontSize = 12.sp); Text("Kode berlaku sekitar " + (deviceCode!!.expiresIn / 60) + " menit. Kembali ke Xvm setelah menyetujui.", color = Muted, fontSize = 11.sp) } },
            confirmButton = {
                TextButton(onClick = {
                    val url = deviceCode?.verificationUri
                    if (url != null) {
                        runCatching {
                            CustomTabsIntent.Builder()
                                .setShowTitle(true)
                                .build()
                                .launchUrl(context, Uri.parse(url))
                        }.onFailure {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                }) { Text("Buka GitHub", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { if (!authBusy) deviceCode = null }) { Text("Tutup", color = Muted) } }
        )
    }

    if (showAdd) {
        AddSessionDialog(
            onDismiss = { showAdd = false },
            onCreate = { platform, name ->
                showAdd = false
                val token = TokenVault.access(context)
                if (token.isNullOrBlank()) {
                    statusMessage = "Login GitHub terlebih dahulu."
                } else if (!createBusy) {
                    createBusy = true
                    statusMessage = "Sedang membuat Linux Codespace…"
                    scope.launch {
                        runCatching { GitHubAuth.createLinuxCodespace(token, name.ifBlank { "Xvm Linux" }) }
                            .onSuccess { created ->
                                val newSession = VmSession(System.currentTimeMillis(), name.ifBlank { "Linux Desktop" }, Platform.LINUX, created.name, created.webUrl)
                                persist(sessions + newSession)
                                statusMessage = "Linux Codespace berhasil dibuat."
                            }
                            .onFailure { statusMessage = "Gagal membuat Codespace: ${it.message}" }
                        createBusy = false
                    }
                }
            }
        )
    }

    if (showSessionMenu) {
        AlertDialog(
            onDismissRequest = { if (!deleteBusy) showSessionMenu = false },
            containerColor = Surface2,
            title = { Text("Hapus sesi dan Codespace?", color = White, fontWeight = FontWeight.Bold) },
            text = { Text("Xvm akan menghapus sesi dari aplikasi dan mengirim perintah penghapusan Codespace terkait di akun GitHub. Tindakan ini tidak dapat dibatalkan.", color = Muted) },
            confirmButton = {
                TextButton(enabled = !deleteBusy, onClick = {
                    val item = active
                    val token = TokenVault.access(context)
                    if (item == null) {
                        showSessionMenu = false
                    } else if (item.codespaceName.isNotBlank() && token.isNullOrBlank()) {
                        statusMessage = "Login GitHub kembali sebelum menghapus Codespace."
                        showSessionMenu = false
                    } else if (!deleteBusy) {
                        deleteBusy = true
                        scope.launch {
                            try {
                                if (item.codespaceName.isNotBlank()) {
                                    GitHubAuth.deleteCodespace(token!!, item.codespaceName)
                                }
                                persist(sessions.filterNot { it.id == item.id })
                                prefs.edit().remove("desktop_" + item.id).apply()
                                active = null
                                page = "home"
                                statusMessage = "Sesi dan Codespace berhasil dihapus."
                                showSessionMenu = false
                            } catch (error: Exception) {
                                statusMessage = "Gagal menghapus Codespace: ${error.message}"
                            } finally {
                                deleteBusy = false
                            }
                        }
                    }
                }) { Text(if (deleteBusy) "Menghapus…" else "Hapus semuanya", color = Danger) }
            },
            dismissButton = {
                TextButton(enabled = !deleteBusy, onClick = { showSessionMenu = false }) { Text("Batal", color = Muted) }
            }
        )
    }
}

@Composable
private fun HomePage(
    sessions: List<VmSession>,
    githubUser: String?,
    statusMessage: String,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onAdd: () -> Unit,
    onAbout: () -> Unit,
    onOpen: (VmSession) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Bg).statusBarsPadding().padding(horizontal = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 26.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(44.dp).background(Surface2, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.Image(
                    painter = painterResource(R.drawable.xvm_mark),
                    contentDescription = "Logo Xvm",
                    modifier = Modifier.size(35.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Xvm", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text("YOUR VIRTUAL SPACE", color = Muted, fontSize = 9.sp, letterSpacing = 2.sp)
            }
            IconButton(onClick = onAbout) {
                Icon(Icons.Default.Info, contentDescription = "About", tint = Muted)
            }
        }

        Row(Modifier.fillMaxWidth().background(SurfaceColor, RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(if (githubUser == null) "GitHub belum terhubung" else "@$githubUser", color = White, fontWeight = FontWeight.SemiBold); Text(statusMessage.ifBlank { "Login untuk membuat Codespace milikmu." }, color = Muted, fontSize = 11.sp) }
            if (githubUser == null) TextButton(onClick = onLogin) { Text("Login", color = Accent) } else TextButton(onClick = onLogout) { Text("Keluar", color = Danger) }
        }
        Text("Workspace", color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Kelola lingkungan virtualmu.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth().background(SurfaceColor, RoundedCornerShape(18.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.CloudQueue, contentDescription = null, tint = Accent, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Cloud connection", color = White, fontWeight = FontWeight.SemiBold)
                Text(if (githubUser == null) "Login GitHub untuk menghubungkan" else "GitHub Codespaces · Linux", color = Muted, fontSize = 12.sp)
            }
            Box(Modifier.size(8.dp).background(Color(0xFFFFC15C), CircleShape))
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sesi kamu", color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${sessions.size} sesi", color = Muted, fontSize = 12.sp)
        }

        if (sessions.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(Modifier.size(76.dp).background(SurfaceColor, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.DesktopWindows, contentDescription = null, tint = Muted, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Belum ada sesi", color = White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("Buat sesi pertamamu untuk memulai.", color = Muted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(11.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(sessions, key = { it.id }) { session ->
                    SessionCard(session = session, onClick = { onOpen(session) })
                }
            }
        }

        Button(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp).height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent)
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Tambah Sesi", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SessionCard(session: VmSession, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().background(SurfaceColor, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp).background(Surface2, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Text(session.platform.symbol, color = Accent, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(session.name, color = White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(session.platform.label, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Icon(Icons.Default.ChevronRight, contentDescription = "Buka", tint = Muted)
    }
}

@Composable
private fun AddSessionDialog(onDismiss: () -> Unit, onCreate: (Platform, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface2,
        title = { Text("Buat Linux Desktop", color = White, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Xvm akan membuat komputer Linux di akun GitHub kamu.", color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(12.dp))
                GuideStep("1", "Buat sesi", "Tekan tombol Buat Linux Desktop di bawah.")
                GuideStep("2", "Tunggu proses", "Pembuatan Codespace bisa memerlukan beberapa menit.")
                GuideStep("3", "Hubungkan", "Setelah sesi muncul, buka sesi dan ikuti panduan untuk membuka desktop.")
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama sesi (opsional)") },
                    placeholder = { Text("Linux Desktop") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = White, unfocusedTextColor = White,
                        focusedBorderColor = Accent, unfocusedBorderColor = Muted,
                        focusedLabelColor = Accent, unfocusedLabelColor = Muted
                    )
                )
                Text("Catatan: sesi memakai kuota GitHub Codespaces milik akunmu.", color = Muted, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(Platform.LINUX, name.ifBlank { "Linux Desktop" }) }) {
                Text("Buat Linux Desktop", color = Accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal", color = Muted) } }
    )
}

@Composable
private fun GuideStep(number: String, title: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .background(SurfaceColor, RoundedCornerShape(13.dp)).padding(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.size(28.dp).background(Accent, CircleShape), contentAlignment = Alignment.Center) {
            Text(number, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(detail, color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun RemotePlaceholder(
    session: VmSession?,
    desktopUrl: String,
    onUrlChange: (String) -> Unit,
    onBack: () -> Unit,
    onMenu: () -> Unit,
    onConnect: () -> Unit,
    autoConnectBusy: Boolean,
    autoConnectMessage: String,
    readiness: List<Boolean>,
    onAutoConnect: () -> Unit
) {
    val context = LocalContext.current
    var error by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = White) }
            Column(Modifier.weight(1f)) {
                Text(session?.name ?: "Linux Desktop", color = White, fontWeight = FontWeight.Bold)
                Text("Pengaturan koneksi", color = Muted, fontSize = 12.sp)
            }
            IconButton(onClick = onMenu) { Icon(Icons.Default.MoreVert, contentDescription = "Menu sesi", tint = White) }
        }
        Spacer(Modifier.height(12.dp))
        Text("Hubungkan desktop", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text("Ikuti langkah berikut. Halaman ini tetap portrait agar mudah digunakan.", color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(12.dp))
        GuideStep("1", "Hubungkan otomatis", "Xvm akan mencari alamat desktop dari akun GitHub kamu.")
        GuideStep("2", "Tunggu pemeriksaan", "Xvm akan menunggu proses persiapan otomatis. Jangan tekan ulang selama pemeriksaan berlangsung.")
        GuideStep("3", "Selesai", "Xvm akan membuka desktop dalam layar penuh.")
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().background(SurfaceColor, RoundedCornerShape(14.dp)).padding(12.dp)) {
            Text("Pemeriksaan langsung", color = White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            listOf("Akses API GitHub terverifikasi", "Codespace berstatus aktif", "Alamat desktop berhasil disiapkan").forEachIndexed { index, label ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Checkbox(
                        checked = readiness.getOrElse(index) { false },
                        onCheckedChange = null,
                        enabled = false,
                        colors = CheckboxDefaults.colors(checkedColor = Color(0xFF38C98A), uncheckedColor = Muted, disabledCheckedColor = Color(0xFF38C98A), disabledUncheckedColor = Muted)
                    )
                    Text(label, color = if (readiness.getOrElse(index) { false }) White else Muted, fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    Text(if (readiness.getOrElse(index) { false }) "Siap" else "Menunggu", color = if (readiness.getOrElse(index) { false }) Color(0xFF38C98A) else Muted, fontSize = 10.sp)
                }
            }
            Text("Centang ketiga berarti alamat desktop siap. Akses port Private dan koneksi VNC akan diverifikasi langsung di viewer agar sesi login GitHub bisa digunakan.", color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Spacer(Modifier.height(12.dp))
        val desktopAddressReady = readiness.size >= 3 && readiness.all { it }
        Button(
            onClick = { if (desktopAddressReady) onConnect() else onAutoConnect() },
            enabled = !autoConnectBusy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            shape = RoundedCornerShape(14.dp)
        ) {
            if (autoConnectBusy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
            else Icon(Icons.Default.Bolt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (autoConnectBusy) "Mencari desktop…" else if (desktopAddressReady) "Hubungkan Desktop" else if (autoConnectMessage.startsWith("Pemeriksaan berhenti:")) "Coba Lagi" else "Hubungkan Otomatis", fontWeight = FontWeight.Bold)
        }
        if (autoConnectMessage.isNotBlank()) Text(autoConnectMessage, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
        Text("Penting: biarkan port tetap Private. Jangan ubah menjadi Public.", color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun RemoteDesktopViewer(url: String, onBack: () -> Unit) {
    var diagnostic by remember(url) { mutableStateOf("Memuat noVNC…") }
    var lastConsole by remember(url) { mutableStateOf("") }
    var failed by remember(url) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    val returnUrl = Uri.parse(url).buildUpon()
                        .appendQueryParameter("logging", "debug")
                        .appendQueryParameter("reconnect", "1")
                        .appendQueryParameter("reconnect_delay", "2000")
                        .build()
                        .toString()
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                            val line = "JS ${message.messageLevel()}: ${message.message()}"
                            lastConsole = line.take(700)
                            if (line.contains("websocket", true) || line.contains("connect", true) ||
                                line.contains("error", true) || line.contains("failed", true)) {
                                diagnostic = line.take(700)
                            }
                            return true
                        }
                    }
                    var sentToDesktopAfterLogin = false
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, address: String, favicon: android.graphics.Bitmap?) {
                            failed = false
                            diagnostic = "Membuka halaman desktop…"
                        }
                        override fun onPageFinished(view: WebView, address: String) {
                            val current = Uri.parse(address)
                            val onGitHub = current.host == "github.com" || current.host == "www.github.com"
                            val stillAuthenticating = current.path?.startsWith("/login") == true ||
                                current.path?.startsWith("/sessions") == true ||
                                current.path?.contains("two-factor") == true
                            if (onGitHub && !stillAuthenticating && !sentToDesktopAfterLogin) {
                                // GitHub sometimes lands on the account dashboard instead of return_to.
                                // Once the authenticated account page is reached, continue to the private port.
                                sentToDesktopAfterLogin = true
                                view.post { view.loadUrl(returnUrl) }
                                diagnostic = "Login GitHub berhasil. Membuka desktop…"
                                return
                            }
                            diagnostic = if (address.contains(".app.github.dev")) {
                                "Halaman noVNC terbuka. Menunggu koneksi WebSocket ke VNC…"
                            } else {
                                "Menunggu autentikasi GitHub…"
                            }
                        }
                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) {
                                failed = true
                                diagnostic = "HTTP/WebView ${error.errorCode}: ${error.description}"
                            }
                        }
                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            if (request.isForMainFrame || request.url.toString().contains("websockify", true)) {
                                failed = true
                                diagnostic = "HTTP ${response.statusCode} pada ${request.url.host}${request.url.path}"
                            }
                        }
                    }
                    // Codespaces Private ports are authorized by GitHub browser cookies.
                    // The app's OAuth Device Flow token is separate from WebView cookies,
                    // and Custom Tabs/Chrome cookies are not shared with this WebView.
                    // Start the sign-in flow inside this WebView and return to the private port.
                    val loginUrl = Uri.Builder()
                        .scheme("https")
                        .authority("github.com")
                        .appendPath("login")
                        .appendQueryParameter("return_to", returnUrl)
                        .build()
                        .toString()
                    loadUrl(loginUrl)
                }
            }
        )
        if (failed || diagnostic.contains("websocket", true) || diagnostic.contains("error", true) ||
            diagnostic.contains("HTTP 4", true) || diagnostic.contains("HTTP 5", true) ||
            diagnostic.contains("failed", true)) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color(0xEE111A2B)).padding(12.dp)
            ) {
                Text("Diagnostik koneksi Xvm", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(diagnostic.take(700), color = Color(0xFFFFC4C8), fontSize = 11.sp, lineHeight = 15.sp)
                if (lastConsole.isNotBlank() && lastConsole != diagnostic) {
                    Text(lastConsole.take(500), color = Color(0xFFB8C7E8), fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Color(0x88000000), CircleShape)
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = Color.White)
        }
    }
}

@Composable
private fun AboutPage(onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().padding(22.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = White) }
        Spacer(Modifier.height(28.dp))
        Box(Modifier.size(76.dp).background(Surface2, RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(
                painter = painterResource(R.drawable.xvm_mark),
                contentDescription = "Logo Xvm",
                modifier = Modifier.size(60.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text("Xvm", color = White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Version 1.2.1", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        InfoRow("Developer", "piiZx")
        InfoRow("Platform", "Android")
        InfoRow("Status", "Early development")
        Spacer(Modifier.height(20.dp))
        Text("Tentang aplikasi", color = White, fontWeight = FontWeight.Bold)
        Text(
            "Xvm adalah aplikasi pengelola sesi lingkungan virtual. Aplikasi ini gratis digunakan saat ini. Kebijakan harga dapat berubah sesuai kebijakan developer.",
            color = Muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp)
        )
        Spacer(Modifier.height(18.dp))
        Text(
            "Dilarang memodifikasi, mendistribusikan ulang, atau menggunakan bagian aplikasi ini tanpa izin developer.",
            color = Muted, fontSize = 12.sp, lineHeight = 18.sp
        )
        Spacer(Modifier.weight(1f))
        Button(
            onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/6285129853168"))) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Surface2)
        ) { Icon(Icons.Default.BugReport, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Laporkan Bug") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://whatsapp.com/channel/0029VbDlzlq2phHNpX6Suo24"))) },
            modifier = Modifier.fillMaxWidth()
        ) { Icon(Icons.Default.Campaign, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Join Channel") }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontSize = 13.sp)
        Text(value, color = White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

private fun loadSessions(raw: String): List<VmSession> = runCatching {
    val arr = JSONArray(raw)
    buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val platform = Platform.valueOf(obj.optString("platform", "ANDROID"))
            add(VmSession(obj.optLong("id"), obj.optString("name"), platform, obj.optString("codespaceName"), obj.optString("webUrl")))
        }
    }
}.getOrDefault(emptyList())

private fun saveSessions(sessions: List<VmSession>): String {
    val arr = JSONArray()
    sessions.forEach {
        arr.put(JSONObject().put("id", it.id).put("name", it.name).put("platform", it.platform.name).put("codespaceName", it.codespaceName).put("webUrl", it.webUrl))
    }
    return arr.toString()
}
