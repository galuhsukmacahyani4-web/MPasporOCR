package com.example.m_pasporocr

import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.InputStream

class MainActivity : AppCompatActivity() {

    private lateinit var imgPreview: ImageView
    private lateinit var etNik: EditText
    private lateinit var etNama: EditText
    private lateinit var etTglLahir: EditText
    private lateinit var etJk: EditText
    private lateinit var etStatus: EditText

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) { imgPreview.setImageURI(uri); prosesOCR(uri) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        imgPreview = findViewById(R.id.imgPreview)
        etNik = findViewById(R.id.etNik)
        etNama = findViewById(R.id.etNama)
        etTglLahir = findViewById(R.id.etTglLahir)
        etJk = findViewById(R.id.etJk)
        etStatus = findViewById(R.id.etStatus)

        findViewById<TextView>(R.id.lblNama).text = "Nama Pemohon *"
        findViewById<TextView>(R.id.lblNik).text = "Masukkan NIK *"
        findViewById<TextView>(R.id.lblTgl).text = "Tanggal Lahir *"
        findViewById<TextView>(R.id.lblJk).text = "Jenis Kelamin *"
        findViewById<TextView>(R.id.lblStatus).text = "Status Sipil *"

        imgPreview.setOnClickListener { pickImage.launch("image/*") }
        findViewById<Button>(R.id.btnSimpan).setOnClickListener {
            Toast.makeText(this, "Data disimpan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun prosesOCR(uri: Uri) {
        Toast.makeText(this, "Membaca KTP...", Toast.LENGTH_SHORT).show()
        try {
            val input: InputStream? = contentResolver.openInputStream(uri)
            val bitmap = BitmapFactory.decodeStream(input)
            input?.close()
            if (bitmap == null) { Toast.makeText(this, "Gambar gagal dimuat", Toast.LENGTH_LONG).show(); return }

            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { vt -> parseData(vt.text) }
                .addOnFailureListener { e -> Toast.makeText(this, "OCR Gagal: ${e.message}", Toast.LENGTH_LONG).show() }
        } catch (e: Exception) {
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ===== KOREKSI KARAKTER NIK =====
    private fun koreksiNik(s: String): String {
        val map = mapOf(
            'O' to '0', 'D' to '0', 'Q' to '0', 'l' to '1', 'I' to '1',
            'Z' to '2', 'E' to '3', 'A' to '4', 'S' to '5', 'G' to '6',
            'T' to '7', 'B' to '8', 'F' to '9'
        )
        val sb = StringBuilder()
        for (c in s) { if (c.isDigit()) sb.append(c); else if (map.containsKey(c)) sb.append(map[c]) }
        return sb.toString()
    }

    // ===== PARSER BERBASIS POSISI BARIS (KUNCI PERBAIKAN) =====
    private fun parseData(teks: String) {
        val lines = teks.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val all = lines.joinToString(" ")

        // Kata kunci yang BUKAN nama
        val bukanNama = setOf(
            "PROVINSI","KABUPATEN","KECAMATAN","KEL","DESA","RT","RW","RT/RW","KEL/DESA",
            "PEREMPUAN","LAKI","LAKI-LAKI","ISLAM","KRISTEN","KATOLIK","HINDU","BUDHA","KONGHUCU",
            "WNI","SEUMUR","HIDUP","PELAJAR","MAHASISWA","KAWIN","BELUM","CERAI","BELUMKAWIN",
            "NIK","NAMA","TEMPAT","TGL","TANGGAL","LAHIR","JENIS","KELAMIN","ALAMAT","AGAMA",
            "STATUS","PERKAWINAN","PEKERJAAN","KEWARGANEGARAAN","BERLAKU","HINGGA","GOL","DARAH",
            "JL","DUSUN","BLOK","NO","MANOKWARI","MANOKWAR","BARAT"
        )

        // 1. NIK — cari baris "NIK" lalu ambil baris berikutnya yang banyak digit
        var nik = Regex("\\d{16}").find(all)?.value ?: ""
        if (nik.isEmpty()) {
            for (i in lines.indices) {
                val up = lines[i].uppercase().replace(" ", "")
                if (up == "NIK" || up.startsWith("NIK:")) {
                    // ambil baris ini + baris berikutnya
                    val gabung = lines[i] + " " + lines.getOrElse(i + 1) { "" }
                    val d = koreksiNik(gabung)
                    if (d.length >= 16) { nik = d.substring(0, 16); break }
                }
            }
        }
        if (nik.isEmpty()) {
            for (l in lines) {
                val d = koreksiNik(l)
                if (d.length >= 16) { nik = d.substring(0, 16); break }
            }
        }

        // 2. NAMA — cari baris "Nama", lalu ambil baris berikutnya yang huruf kapital
        var nama = ""
        for (i in lines.indices) {
            val up = lines[i].uppercase().replace(" ", "")
            if (up == "NAMA" || up.startsWith("NAMA:")) {
                // Cek apakah nilai ada di baris ini sendiri
                val setelah = lines[i].substringAfter("Nama", "").substringAfter(":", "").trim()
                if (setelah.isNotEmpty() && setelah.length > 2) {
                    nama = setelah; break
                }
                // Kalau kosong, cari di baris berikutnya
                for (j in (i + 1) until minOf(i + 6, lines.size)) {
                    val cand = lines[j].trim()
                    if (cand.length < 3) continue
                    if (!cand.matches(Regex("^[A-Za-z][A-Za-z .,'\\-]+$"))) continue
                    // tolak jika semua kata adalah kata kunci non-nama
                    val words = cand.uppercase().split(" ").filter { it.length > 1 }
                    if (words.isNotEmpty() && words.all { bukanNama.contains(it) }) continue
                    // tolak jika mengandung tanggal
                    if (cand.contains(Regex("\\d{2}[-/]\\d{2}"))) continue
                    nama = cand; break
                }
                break
            }
        }
        // Fallback: cari baris yang berisi huruf kapital >2 kata, bukan kata kunci
        if (nama.isEmpty()) {
            for (l in lines) {
                val words = l.uppercase().split(" ").filter { it.length > 1 }
                if (words.size in 2..5 && l.matches(Regex("^[A-Za-z][A-Za-z .,'\\-]+$"))
                    && words.none { bukanNama.contains(it) }
                    && !l.contains(Regex("\\d"))) {
                    nama = l; break
                }
            }
        }

        // 3. TANGGAL LAHIR
        var tgl = Regex("\\d{2}[-/]\\d{2}[-/]\\d{4}").find(all)?.value?.replace("-", "/") ?: ""

        // 4. JK
        var jk = when {
            all.uppercase().contains("PEREMPUAN") -> "Perempuan"
            all.uppercase().contains("LAKI") -> "Laki-Laki"
            else -> ""
        }

        // 5. STATUS
        val sa = all.uppercase().replace(" ", "")
        var status = when {
            sa.contains("BELUMKAWIN") || sa.contains("BELUM") -> "Belum Kawin"
            sa.contains("CERAIHIDUP") -> "Cerai Hidup"
            sa.contains("CERAIMATI") -> "Cerai Mati"
            sa.contains("KAWIN") -> "Kawin"
            else -> ""
        }

        etNik.setText(nik); etNama.setText(nama); etTglLahir.setText(tgl)
        etJk.setText(jk); etStatus.setText(status)

        val kurang = mutableListOf<String>()
        if (nik.length != 16) kurang.add("NIK")
        if (nama.isEmpty()) kurang.add("Nama")
        if (tgl.isEmpty()) kurang.add("Tanggal")
        if (jk.isEmpty()) kurang.add("JK")
        if (status.isEmpty()) kurang.add("Status")

        AlertDialog.Builder(this)
            .setTitle(if (kurang.isEmpty()) "✅ Auto-fill Berhasil" else "⚠️ Perlu Koreksi")
            .setMessage(if (kurang.isEmpty()) "Semua data terisi otomatis. Silakan verifikasi."
            else "Perlu dicek: ${kurang.joinToString(", ")}")
            .setPositiveButton("OK", null).show()
    }
}