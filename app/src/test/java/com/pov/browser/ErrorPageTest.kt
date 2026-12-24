package com.pov.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorPageTest {
    @Test
    fun everyCauseGetsItsOwnPage() {
        val expected = mapOf(
            "net::ERR_INTERNET_DISCONNECTED" to PageError.OFFLINE,
            "net::ERR_NAME_NOT_RESOLVED" to PageError.NOT_FOUND,
            "net::ERR_CONNECTION_TIMED_OUT" to PageError.TIMEOUT,
            "net::ERR_TIMED_OUT" to PageError.TIMEOUT,
            "net::ERR_CONNECTION_REFUSED" to PageError.REFUSED,
            "net::ERR_ADDRESS_UNREACHABLE" to PageError.REFUSED,
            "net::ERR_CERT_DATE_INVALID" to PageError.CERTIFICATE,
            "net::ERR_SSL_PROTOCOL_ERROR" to PageError.CERTIFICATE,
            "net::ERR_CLEARTEXT_NOT_PERMITTED" to PageError.INSECURE,
            "net::ERR_TOO_MANY_REDIRECTS" to PageError.OTHER,
            "HTTP 401" to PageError.LOGIN,
            "HTTP 500" to PageError.OTHER,
            "" to PageError.OTHER,
        )
        for ((code, error) in expected) assertEquals(code, error, PageError.of(code))
    }
}
