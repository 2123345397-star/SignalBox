package com.signalbox.domain.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppUpdateEvaluatorTest {

    private val baseUrl = "http://47.114.104.30/signalbox/"
    private val host = "47.114.104.30"
    private val validSha = "7DF300AFCDCD2B76126CD6DB3A563BF44FC0C47F7BB16ECB4BCA0A20ACEDFE69"

    @Test
    fun `accepts newer release with relative apk path and normalizes sha256`() {
        val outcome = AppUpdateEvaluator.evaluate(
            currentVersionCode = 1,
            manifest = AppUpdateRelease(
                versionCode = 2,
                versionName = "0.2.0",
                apkUrl = "SignalBox-v0.2.0.apk",
                sha256 = validSha,
                changelog = "修复同步体验"
            ),
            baseUrl = baseUrl,
            allowedHost = host
        )

        assertTrue(outcome is UpdateCheckOutcome.UpdateAvailable)
        val release = (outcome as UpdateCheckOutcome.UpdateAvailable).release
        assertEquals("http://47.114.104.30/signalbox/SignalBox-v0.2.0.apk", release.apkUrl)
        assertEquals(validSha.lowercase(), release.sha256)
    }

    @Test
    fun `returns UpToDate when remote versionCode is equal or older`() {
        val outcome = AppUpdateEvaluator.evaluate(
            currentVersionCode = 2,
            manifest = AppUpdateRelease(
                versionCode = 2,
                versionName = "0.2.0",
                apkUrl = "SignalBox-v0.2.0.apk",
                sha256 = validSha
            ),
            baseUrl = baseUrl,
            allowedHost = host
        )
        assertEquals(UpdateCheckOutcome.UpToDate, outcome)
    }

    @Test
    fun `rejects untrusted host or missing sha256`() {
        val badHost = AppUpdateEvaluator.evaluate(
            currentVersionCode = 1,
            manifest = AppUpdateRelease(
                versionCode = 2,
                versionName = "0.2.0",
                apkUrl = "http://evil.example.com/fake.apk",
                sha256 = validSha
            ),
            baseUrl = baseUrl,
            allowedHost = host
        )
        assertTrue(badHost is UpdateCheckOutcome.InvalidManifest)

        val badSha = AppUpdateEvaluator.evaluate(
            currentVersionCode = 1,
            manifest = AppUpdateRelease(
                versionCode = 2,
                versionName = "0.2.0",
                apkUrl = "SignalBox-v0.2.0.apk",
                sha256 = "not-a-sha256"
            ),
            baseUrl = baseUrl,
            allowedHost = host
        )
        assertTrue(badSha is UpdateCheckOutcome.InvalidManifest)

        val placeholderManifest = AppUpdateEvaluator.evaluate(
            currentVersionCode = 1,
            manifest = null,
            baseUrl = baseUrl,
            allowedHost = host
        )
        assertTrue(placeholderManifest is UpdateCheckOutcome.InvalidManifest)
    }

    @Test
    fun `rejects apk url with mismatched port or embedded userInfo`() {
        val mismatchedPort = AppUpdateEvaluator.evaluate(
            currentVersionCode = 1,
            manifest = AppUpdateRelease(
                versionCode = 2,
                versionName = "0.2.0",
                apkUrl = "http://47.114.104.30:8443/signalbox/SignalBox-v0.2.0.apk",
                sha256 = validSha
            ),
            baseUrl = baseUrl,
            allowedHost = host
        )
        assertTrue(mismatchedPort is UpdateCheckOutcome.InvalidManifest)

        val withUserInfo = AppUpdateEvaluator.evaluate(
            currentVersionCode = 1,
            manifest = AppUpdateRelease(
                versionCode = 2,
                versionName = "0.2.0",
                apkUrl = "http://user:pass@47.114.104.30/signalbox/SignalBox-v0.2.0.apk",
                sha256 = validSha
            ),
            baseUrl = baseUrl,
            allowedHost = host
        )
        assertTrue(withUserInfo is UpdateCheckOutcome.InvalidManifest)

        val matchingExplicitPort = AppUpdateEvaluator.evaluate(
            currentVersionCode = 1,
            manifest = AppUpdateRelease(
                versionCode = 2,
                versionName = "0.2.0",
                apkUrl = "http://47.114.104.30:8080/signalbox/SignalBox-v0.2.0.apk",
                sha256 = validSha
            ),
            baseUrl = "http://47.114.104.30:8080/signalbox/",
            allowedHost = host
        )
        assertTrue(matchingExplicitPort is UpdateCheckOutcome.UpdateAvailable)
    }
}
