package app.cineark.tv.core.data.net

import android.security.NetworkSecurityPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkConfigTest {
    @Test fun updateAndMetadataDomainsDisallowCleartextOnBothClients() {
        val policy = NetworkSecurityPolicy.getInstance()
        for (host in listOf("github.com", "api.github.com", "raw.githubusercontent.com",
            "release-assets.githubusercontent.com", "api.themoviedb.org", "image.tmdb.org",
            "m.douban.com", "img.doubanio.com", "api.graphql.imdb.com", "api.dandanplay.net")) {
            assertFalse(host, policy.isCleartextTrafficPermitted(host))
        }
        assertTrue(policy.isCleartextTrafficPermitted("192.168.1.5"))
    }
}
