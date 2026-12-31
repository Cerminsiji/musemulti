package com.museai.container

import org.json.JSONArray
import org.json.JSONObject

/**
 * Rak Skill — honest catalog of Muse skills for the team.
 *
 * A catalog card is NOT an installed skill: nothing here installs or runs
 * third-party code on the phone. Entries carry provider, official repo,
 * license, category, usefulness, verification status, install method,
 * team-data permission, and risk, so Fatih can decide before installing
 * a skill in Muse itself. Imported manifests are validated, HTTPS-only,
 * credential fields are rejected, and unknown skills can never run
 * arbitrary code from this app.
 */

enum class SkillStatus(val label: String) {
    VERIFIED_NOT_INSTALLED("Terverifikasi • belum terpasang di sini"),
    INSTALLED_IN_MUSE("Terpasang di Muse Fatih"),
    UNVERIFIED("Belum terverifikasi"),
    REJECTED("Ditolak")
}

data class TeamSkill(
    val id: String,
    val name: String,
    val provider: String,
    /** Official https repo/page. Never a credential. */
    val repoUrl: String,
    val license: String = "Tidak diketahui",
    val category: String = "Lainnya",
    val usefulness: String = "",
    val status: SkillStatus = SkillStatus.UNVERIFIED,
    val installMethod: String = "",
    /** Team data categories this skill may touch when shared. */
    val dataCategories: List<TeamDataCategory> = emptyList(),
    val risk: String = "",
    val lastCheckedEpochMs: Long = 0L,
    val imported: Boolean = false
)

object SkillCatalog {
    // Seed entries are filled from verified research (repo, license,
    // SKILL.md checked). Status stays honest: catalog != installed.
    fun seed(): List<TeamSkill> = SEED

    fun registry(state: TeamWorkspaceState): List<TeamSkill> {
        val importedById = state.importedSkills.associateBy { it.id }
        val merged = seed().map { importedById[it.id] ?: it }
        val extra = state.importedSkills.filter { imported ->
            seed().none { it.id == imported.id }
        }
        return (merged + extra).sortedWith(
            compareBy<TeamSkill> { it.category }.thenBy { it.name }
        )
    }

    private val credentialKeys = listOf(
        "password", "token", "secret", "api_key", "apikey", "credential",
        "cookie", "private_key", "access_key"
    )

    /** Validate one manifest object; throws with an honest reason. */
    fun parseManifestSkill(obj: JSONObject): TeamSkill {
        val keys = obj.keys().asSequence().map { it.lowercase() }.toList()
        val bad = keys.firstOrNull { key ->
            credentialKeys.any { key.contains(it) }
        }
        require(bad == null) {
            "Manifest skill ditolak: field kredensial '$bad' tidak boleh ada"
        }
        val id = obj.optString("id").trim()
        val name = obj.optString("name").trim()
        val repoUrl = obj.optString("repoUrl").trim()
        require(id.isNotBlank() && name.isNotBlank()) {
            "Manifest skill wajib punya id dan name"
        }
        require(repoUrl.startsWith("https://")) {
            "Manifest skill wajib repoUrl https"
        }
        val categories = obj.optJSONArray("dataCategories")?.let { array ->
            List(array.length()) { array.optString(it) }.mapNotNull { raw ->
                TeamDataCategory.entries.firstOrNull { it.name == raw }
            }
        } ?: emptyList()
        return TeamSkill(
            id = id, name = name,
            provider = obj.optString("provider").ifBlank { "Tidak diketahui" },
            repoUrl = repoUrl,
            license = obj.optString("license").ifBlank { "Tidak diketahui" },
            category = obj.optString("category").ifBlank { "Lainnya" },
            usefulness = obj.optString("usefulness"),
            // Imported skills are never claimed verified/installed.
            status = SkillStatus.UNVERIFIED,
            installMethod = obj.optString("installMethod"),
            dataCategories = categories,
            risk = obj.optString("risk"),
            lastCheckedEpochMs = obj.optLong("lastCheckedEpochMs"),
            imported = true
        )
    }

    fun importManifest(
        state: TeamWorkspaceState, rawJson: String
    ): TeamWorkspaceState {
        val root = JSONObject(rawJson)
        val array = root.optJSONArray("skills")
            ?: throw IllegalArgumentException(
                "Manifest wajib berbentuk {\"skills\":[...]}"
            )
        require(array.length() <= 100) { "Manifest maksimal 100 skill" }
        val parsed = List(array.length()) {
            parseManifestSkill(array.getJSONObject(it))
        }
        val byId = state.importedSkills.associateBy { it.id }.toMutableMap()
        parsed.forEach { byId[it.id] = it }
        return state.copy(importedSkills = byId.values.toList())
    }

    fun exportManifest(state: TeamWorkspaceState): String =
        JSONObject().apply {
            put("format", "warkop-muse-skill-manifest")
            put("formatVersion", 1)
            put("skills", JSONArray().apply {
                registry(state).forEach { skill ->
                    put(JSONObject().apply {
                        put("id", skill.id); put("name", skill.name)
                        put("provider", skill.provider)
                        put("repoUrl", skill.repoUrl)
                        put("license", skill.license)
                        put("category", skill.category)
                        put("usefulness", skill.usefulness)
                        put("status", skill.status.name)
                        put("installMethod", skill.installMethod)
                        put(
                            "dataCategories",
                            JSONArray(skill.dataCategories.map { it.name })
                        )
                        put("risk", skill.risk)
                        put("lastCheckedEpochMs", skill.lastCheckedEpochMs)
                    })
                }
            })
        }.toString(2)

    // Filled by verified research; see git history / release notes.
    private val SEED: List<TeamSkill> = listOf(
        TeamSkill(
            id = "muse-video-prompt-skill", name = "Muse Video Prompt Skill",
            provider = "masonmosen (GitHub komunitas)",
            repoUrl = "https://github.com/masonmosen/muse-video-prompt-skill",
            license = "MIT", category = "UGC/Video",
            usefulness = "Workflow prompt video Muse, template enam bagian, penyambungan segmen, verifikasi frame. Relevan UGC Shopee 10 detik.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Salin folder ke custom-skills akun Muse, tambah skill.yaml bila perlu, pin commit",
            dataCategories = listOf(TeamDataCategory.TASKS, TeamDataCategory.FILES),
            risk = "Rendah-sedang: teks + kemungkinan ffmpeg; generate memakai kuota Muse",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "muse-video-virtual-film-crew", name = "Muse Video / Virtual Film Crew",
            provider = "LuoJiangYong (GitHub komunitas)",
            repoUrl = "https://github.com/LuoJiangYong/muse-video-skill",
            license = "MIT", category = "UGC/Video",
            usefulness = "Pra-produksi: script, storyboard, art direction, prompt. Bukan rendering.",
            status = SkillStatus.INSTALLED_IN_MUSE,
            installMethod = "Adaptasi lama terpasang sebagai muse_video_preproduction; update upstream selektif setelah diff",
            dataCategories = listOf(TeamDataCategory.TASKS, TeamDataCategory.FILES),
            risk = "Sedang: bundle besar, adapter downstream bisa berbayar; jangan aktifkan generate berbayar otomatis",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "youtube-skills-for-muse", name = "YouTube Skills for Muse",
            provider = "Qamrul-Hassan (GitHub komunitas)",
            repoUrl = "https://github.com/Qamrul-Hassan/youtube-skills-for-muse",
            license = "MIT", category = "YouTube",
            usefulness = "11 skill: judul/thumbnail, hook, retensi, Shorts, SEO, audit kanal untuk PoY.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Salin folder skill terpilih ke custom-skills akun Muse",
            dataCategories = listOf(TeamDataCategory.ANALYTICS, TeamDataCategory.TASKS),
            risk = "Rendah-sedang: tool Python lokal, baca script dulu; tanpa login/API key menurut repo",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "agent-skills-exalted", name = "Agent Skills (orkestrasi tim)",
            provider = "ExaltedTunic (GitHub komunitas)",
            repoUrl = "https://github.com/ExaltedTunic/agent-skills",
            license = "MIT", category = "Multi-agent",
            usefulness = "Orkestrasi tim, brief terukur, worktree terisolasi, verifikasi diff/log sebelum shipping.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Salin satu folder skill workflow terpilih; jangan pasang konektornya",
            dataCategories = listOf(TeamDataCategory.TASKS, TeamDataCategory.DECISIONS),
            risk = "Sedang: sebagian script Python; baca sebelum menjalankan",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "fashion-ai-video", name = "Fashion AI Video",
            provider = "bloomsX (GitHub komunitas)",
            repoUrl = "https://github.com/bloomsX/fashion-ai-video-skill",
            license = "MIT", category = "UGC/Video",
            usefulness = "Storyboard fashion per adegan, kunci model/produk, caption TikTok/Shopee. Cocok gamis affiliate.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Salin ke custom-skills, tambah skill.yaml",
            dataCategories = listOf(TeamDataCategory.TASKS, TeamDataCategory.FILES),
            risk = "Generate di Seedance/Dreamina milik pengguna; sesuaikan output dengan kebutuhan Shopee",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "content-fleet-multi-agent", name = "Content Fleet Multi-Agent",
            provider = "Alkhasyyatulloh (GitHub komunitas)",
            repoUrl = "https://github.com/Alkhasyyatulloh/muse-skill-content-fleet-multi-agent",
            license = "MIT", category = "Multi-agent",
            usefulness = "Koordinator + worker per kanal, log anti-duplikat, laporan published-vs-stock jujur.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Salin folder, buang bagian donasi/promosi, tambah skill.yaml",
            dataCategories = listOf(TeamDataCategory.TASKS),
            risk = "Rendah: text-only tanpa script; bersihkan promosi saat adaptasi",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "doloopz-muse-skills", name = "Doloopz Muse Skills",
            provider = "doloopz94 (GitHub komunitas Indonesia)",
            repoUrl = "https://github.com/doloopz94/doloopz-muse-skills",
            license = "Campuran per folder (cek LICENSE folder)",
            category = "Video/Android",
            usefulness = "Clipping/Reels, akademik Indonesia, desain, kotlin-patterns, android-clean-architecture.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Per skill saja: cek lisensi folder, buat skill.yaml, baca script. Jangan pasang semua",
            dataCategories = listOf(TeamDataCategory.TASKS, TeamDataCategory.FILES),
            risk = "Sedang: lisensi campuran, script sebagian skill, kode referral promosi di README",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "msatrid-video-craft", name = "Muse Skill Pack (video craft Indonesia)",
            provider = "msatrid (GitHub komunitas)",
            repoUrl = "https://github.com/msatrid/claude-skill-pack",
            license = "Campuran (orisinal MIT, adaptasi per atribusi)",
            category = "UGC/Video",
            usefulness = "Hook 3 detik, QC video affiliate, karakter konsisten, keamanan akun, bahasa Indonesia.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Per folder terpilih + buat skill.yaml; jangan pasang seluruh pack",
            dataCategories = listOf(TeamDataCategory.TASKS, TeamDataCategory.FILES),
            risk = "Sedang: sebagian butuh ffmpeg/Python/Node/Remotion; baca script dulu",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "cocoa-skills", name = "Cocoa Skills (disiplin coding)",
            provider = "liru55 (GitHub komunitas)",
            repoUrl = "https://github.com/liru55/cocoa-skills",
            license = "Berbasis MIT + non-endorsement (cek LICENSE)",
            category = "Coding",
            usefulness = "Verifikasi hasil subagent, disiplin coding/UI, preflight layanan berbayar.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Selektif per folder disiplin/verifikasi saja",
            dataCategories = listOf(TeamDataCategory.TASKS),
            risk = "Sedang bila utuh: ada skill akses akun browser; kecualikan skill kredensial",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "youtube-automation-edgeagent", name = "YouTube Automation",
            provider = "EdgeAgent (GitHub komunitas)",
            repoUrl = "https://github.com/EdgeAgent/youtube-automation-claude",
            license = "MIT", category = "YouTube",
            usefulness = "Pipeline Shorts/kompilasi ffmpeg, paket SEO, QC gate; publish tetap manusia.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Wajib audit script/setup.sh dulu sebelum pasang",
            dataCategories = listOf(TeamDataCategory.ANALYTICS, TeamDataCategory.FILES),
            risk = "Sedang-tinggi eksekusi: setup.sh + pipeline; pastikan hak footage",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "awesome-muse-skills", name = "Awesome Muse Skills (direktori)",
            provider = "aicodedecode (GitHub komunitas)",
            repoUrl = "https://github.com/aicodedecode/awesome-muse-skills",
            license = "MIT repo; impor per folder",
            category = "Direktori",
            usefulness = "Sumber pencarian skill coding/dokumen/desain/video/agent. Bukan paket pasang massal.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Cari di direktori, verifikasi skill terpilih ke repo asal, adaptasi skill.yaml sendiri",
            dataCategories = emptyList(),
            risk = "Sedang-tinggi bila massal: lisensi/kualitas impor tidak seragam",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "android-skills-google", name = "Android Skills resmi Google",
            provider = "Google / Android Developers",
            repoUrl = "https://developer.android.com/tools/agents/android-skills",
            license = "Apache-2.0 (cek LICENSE skill terpilih)",
            category = "Coding/Android",
            usefulness = "Migrasi Compose, UI adaptif, AGP, Navigation, edge-to-edge, R8 untuk pengembangan Warkop.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Pilih satu skill, baca SKILL.md+script, adaptasi jadi custom skill Muse",
            dataCategories = listOf(TeamDataCategory.TASKS),
            risk = "Sedang: sebagian skill menyertakan script/Android CLI; jangan pasang seluruh paket",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "agensi-ugc-ad-video-studio", name = "UGC Ad Video Studio (Agensi)",
            provider = "Agensi marketplace (MCP)",
            repoUrl = "https://www.agensi.io/skills/ugc-ad-video-studio-product-videos-for-e-commerce",
            license = "Per listing (berbasis Apache-2.0 menurut listing)",
            category = "UGC/Video",
            usefulness = "Hook, script, storyboard 9:16, consistency lock, caption, mode budget tanpa render berbayar.",
            status = SkillStatus.UNVERIFIED,
            installMethod = "Eksternal via koneksi MCP Agensi; bukan file skill untuk disalin",
            dataCategories = listOf(TeamDataCategory.FILES),
            risk = "Render memakai saldo Agensi setelah persetujuan; SKILL.md lengkap tidak terbuka publik",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "agensi-shopee-seller-ops", name = "Shopee Seller Ops Indonesia (Agensi)",
            provider = "Agensi marketplace (MCP)",
            repoUrl = "https://www.agensi.io/skills/shopee-seller-ops-indonesia",
            license = "Per listing, tidak untuk disalin",
            category = "Shopee/Marketplace",
            usefulness = "Rencana operasi seller mingguan, listing, kalender promo, balasan chat Indonesia. Hanya merencanakan/mendraf.",
            status = SkillStatus.UNVERIFIED,
            installMethod = "Eksternal via koneksi MCP Agensi",
            dataCategories = listOf(TeamDataCategory.ANALYTICS),
            risk = "Koneksi MCP pihak ketiga; manfaat lebih kecil untuk fokus affiliate/Creator",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "agensi-product-photo-reel", name = "Product Photo to Reel Ad Studio (Agensi, berbayar)",
            provider = "Mas Ajii di Agensi",
            repoUrl = "https://www.agensi.io/skills/product-photo-to-reel-ad-studio-foto-jadi-video-iklan",
            license = "Tidak tampil di listing",
            category = "UGC/Video",
            usefulness = "Foto produk jadi video vertikal 9-15 detik Shopee Video/TikTok/Reels/Shorts.",
            status = SkillStatus.UNVERIFIED,
            installMethod = "Berbayar via Agensi; hanya bila Fatih menyetujui pembelian",
            dataCategories = listOf(TeamDataCategory.FILES),
            risk = "Berbayar, belum ada review, script belum diaudit, tumpang tindih workflow lokal",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "agent-skills-spec", name = "Agent Skills Specification",
            provider = "agentskills.io",
            repoUrl = "https://agentskills.io/specification",
            license = "Lihat situs spesifikasi",
            category = "Referensi",
            usefulness = "Acuan format SKILL.md (name+description, scripts/references/assets) untuk validasi skill.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Referensi saja, bukan untuk dipasang",
            dataCategories = emptyList(),
            risk = "Tidak ada eksekusi dari membaca spesifikasi",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "skills-sh-vercel", name = "skills.sh (direktori Vercel)",
            provider = "Vercel",
            repoUrl = "https://vercel.com/changelog/introducing-skills-the-open-agent-skills-ecosystem",
            license = "CLI MIT menurut repo asal",
            category = "Direktori",
            usefulness = "Direktori penemuan skill agent dan popularitas instalasi.",
            status = SkillStatus.VERIFIED_NOT_INSTALLED,
            installMethod = "Penemuan saja; jangan instal otomatis tanpa audit, adaptasi manual ke Muse",
            dataCategories = emptyList(),
            risk = "npx menjalankan paket CLI; popularitas bukan bukti keamanan",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "sitaka-academic-research", name = "Sitaka Academic Research",
            provider = "triwifarma-commits (GitHub)",
            repoUrl = "https://github.com/triwifarma-commits/sitaka-academic-research-suite",
            license = "MIT", category = "Riset",
            usefulness = "Literatur, DOI, audit sitasi, gap, drafting, DOCX, Mendeley/CSL.",
            status = SkillStatus.INSTALLED_IN_MUSE,
            installMethod = "Adaptasi lokal 1.3.1 terpasang; upgrade hanya setelah diff + audit installer",
            dataCategories = listOf(TeamDataCategory.FILES),
            risk = "Engine Python/MCP + API key opsional; jangan curl|sh installer upstream",
            lastCheckedEpochMs = 1798722000000L
        ),
        TeamSkill(
            id = "supermemory-memory", name = "Supermemory Memory",
            provider = "Supermemory (layanan API)",
            repoUrl = "https://supermemory.ai/llms.txt",
            license = "Layanan API komersial",
            category = "Memori/Multi-agent",
            usefulness = "Simpan/cari memori durable namespace fatih-muse, hanya bila diminta/disetujui.",
            status = SkillStatus.INSTALLED_IN_MUSE,
            installMethod = "Connector custom yang sudah ada; verifikasi migrasi API v5 sebelum simpan baru",
            dataCategories = listOf(TeamDataCategory.DECISIONS),
            risk = "Data keluar ke layanan pihak ketiga; API lama v3/v4 berhenti 31 Des 2026 menurut dokumentasi",
            lastCheckedEpochMs = 1798722000000L
        )
    )
}

object SkillCodec {
    fun encode(skill: TeamSkill): JSONObject = JSONObject().apply {
        put("id", skill.id); put("name", skill.name)
        put("provider", skill.provider); put("repoUrl", skill.repoUrl)
        put("license", skill.license); put("category", skill.category)
        put("usefulness", skill.usefulness); put("status", skill.status.name)
        put("installMethod", skill.installMethod)
        put("dataCategories", JSONArray(skill.dataCategories.map { it.name }))
        put("risk", skill.risk)
        put("lastCheckedEpochMs", skill.lastCheckedEpochMs)
        put("imported", skill.imported)
    }

    fun decode(obj: JSONObject): TeamSkill = TeamSkill(
        id = obj.optString("id"), name = obj.optString("name"),
        provider = obj.optString("provider"),
        repoUrl = obj.optString("repoUrl"),
        license = obj.optString("license").ifBlank { "Tidak diketahui" },
        category = obj.optString("category").ifBlank { "Lainnya" },
        usefulness = obj.optString("usefulness"),
        status = SkillStatus.entries.firstOrNull {
            it.name == obj.optString("status")
        } ?: SkillStatus.UNVERIFIED,
        installMethod = obj.optString("installMethod"),
        dataCategories = obj.optJSONArray("dataCategories")?.let { array ->
            List(array.length()) { array.optString(it) }.mapNotNull { raw ->
                TeamDataCategory.entries.firstOrNull { it.name == raw }
            }
        } ?: emptyList(),
        risk = obj.optString("risk"),
        lastCheckedEpochMs = obj.optLong("lastCheckedEpochMs"),
        imported = obj.optBoolean("imported", true)
    )
}
