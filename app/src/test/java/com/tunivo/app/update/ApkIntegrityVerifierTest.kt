package com.tunivo.app.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkIntegrityVerifierTest {
    @get:Rule val tmp = TemporaryFolder()

    private val inspector = FakeInspector(code = 5, installedSigners = setOf("aa"))
    private fun file(bytes: ByteArray = "apk-bytes".toByteArray()): File = tmp.newFile().also { it.writeBytes(bytes) }
    private fun expected(f: File) = Fixtures.manifest(latest = 10, name = "9.9.10", sha = ApkIntegrityVerifier.sha256(f), size = f.length())
    private fun goodInfo() = ApkInfo("com.tunivo.app", 10, "9.9.10", setOf("aa"))
    private fun verify(f: File, m: UpdateManifest, config: UpdateConfig = Fixtures.config) = ApkIntegrityVerifier(inspector, config).verify(f, m)
    private fun rejected(v: Verification) = (v as Verification.Rejected).failure

    @Test fun `a matching file with the right identity and signer is verified`() {
        val f = file(); inspector.archive = goodInfo()
        assertTrue(verify(f, expected(f)) is Verification.Verified)
    }

    @Test fun `a file of a different size than announced is rejected`() {
        val f = file(); inspector.archive = goodInfo()
        assertEquals(VerificationFailure.SIZE_MISMATCH, rejected(verify(f, expected(f).copy(fileSize = f.length() + 1))))
    }

    @Test fun `checksum mismatch is rejected before the package is even read`() {
        val f = file(); inspector.archive = goodInfo()
        assertEquals(VerificationFailure.CHECKSUM_MISMATCH, rejected(verify(f, expected(f).copy(sha256 = Fixtures.SHA))))
    }

    @Test fun `a correct checksum alone is not enough - unparseable package is rejected`() {
        val f = file(); inspector.archive = null
        assertEquals(VerificationFailure.NOT_AN_APK, rejected(verify(f, expected(f))))
    }

    @Test fun `wrong package id version code and version name are rejected`() {
        val f = file()
        inspector.archive = goodInfo().copy(packageName = "com.other.app")
        assertEquals(VerificationFailure.WRONG_PACKAGE, rejected(verify(f, expected(f))))
        inspector.archive = goodInfo().copy(versionCode = 11)
        assertEquals(VerificationFailure.WRONG_VERSION_CODE, rejected(verify(f, expected(f))))
        inspector.archive = goodInfo().copy(versionName = "1.0.0")
        assertEquals(VerificationFailure.WRONG_VERSION_NAME, rejected(verify(f, expected(f))))
    }

    @Test fun `unsigned package is rejected`() {
        val f = file(); inspector.archive = goodInfo().copy(signerSha256 = emptySet())
        assertEquals(VerificationFailure.NO_SIGNER, rejected(verify(f, expected(f))))
    }

    @Test fun `a package signed by a different key than the installed app is rejected`() {
        val f = file(); inspector.archive = goodInfo().copy(signerSha256 = setOf("bb"))
        assertEquals(VerificationFailure.SIGNER_MISMATCH, rejected(verify(f, expected(f))))
    }

    @Test fun `when an official certificate is pinned the package must carry it`() {
        val f = file()
        val pinned = UpdateConfig("https://a", setOf("a"), false, setOf("cc"), "stable")
        inspector.archive = goodInfo()
        assertEquals(VerificationFailure.SIGNER_NOT_OFFICIAL, rejected(verify(f, expected(f), pinned)))
        inspector.archive = goodInfo().copy(signerSha256 = setOf("cc"))
        inspector.installedSigners = setOf("cc")
        assertTrue(verify(f, expected(f), pinned) is Verification.Verified)
    }

    @Test fun `a missing file is reported as unreadable`() {
        assertEquals(VerificationFailure.UNREADABLE, rejected(verify(File(tmp.root, "gone.apk"), Fixtures.manifest())))
    }

    @Test fun `sha256 matches a known vector`() {
        val f = tmp.newFile().also { it.writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ApkIntegrityVerifier.sha256(f))
    }
}
