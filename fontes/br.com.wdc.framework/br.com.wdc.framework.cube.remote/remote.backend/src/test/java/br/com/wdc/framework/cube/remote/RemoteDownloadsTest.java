package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.Test;

import br.com.wdc.framework.cube.Download;

/** A download's address: signed for its session, good until it expires, and only for the download it names. */
public class RemoteDownloadsTest {

    private static final long NOW = 1_800_000_000L;

    private final RemoteAppSecurity security = RemoteAppSecurity.withKey(new byte[32]);
    private final RemoteDownloads downloads = new RemoteDownloads("session-a", this.security);

    private static Download hello() {
        return Download.of("hello.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));
    }

    /** The id, the expiry and the signature of an address {@code download/<id>?exp=<exp>&sig=<sig>}. */
    private static String[] partsOf(String url) {
        var id = url.substring("download/".length(), url.indexOf('?'));
        var exp = url.substring(url.indexOf("exp=") + 4, url.indexOf('&'));
        var sig = url.substring(url.indexOf("sig=") + 4);
        return new String[] { id, exp, sig };
    }

    private Optional<Download> find(String url, long now) {
        var parts = partsOf(url);
        return this.downloads.find(parts[0], parts[1], parts[2], now);
    }

    @Test
    public void anAddressFindsItsDownloadUntilItExpires() {
        var download = hello();
        var url = this.downloads.urlOf(download, NOW);
        assertSame(download, this.find(url, NOW).orElseThrow());
        assertSame(download, this.find(url, NOW + RemoteDownloads.LIFETIME_SECONDS - 1).orElseThrow());
        assertTrue(this.find(url, NOW + RemoteDownloads.LIFETIME_SECONDS).isEmpty());
    }

    @Test
    public void theSameDownloadKeepsItsAddressAndGetsANewOneOnceItExpired() {
        var download = hello();
        var url = this.downloads.urlOf(download, NOW);
        assertEquals(url, this.downloads.urlOf(download, NOW + 10));
        var later = this.downloads.urlOf(download, NOW + RemoteDownloads.LIFETIME_SECONDS);
        assertNotEquals(url, later);
        assertTrue(this.find(later, NOW + RemoteDownloads.LIFETIME_SECONDS).isPresent());
    }

    @Test
    public void anAddressOfAnotherSessionOrChangedIsNotFound() {
        var url = this.downloads.urlOf(hello(), NOW);
        var parts = partsOf(url);

        var other = new RemoteDownloads("session-b", this.security);
        other.urlOf(hello(), NOW);
        assertTrue("another session's signature", other.find(parts[0], parts[1], parts[2], NOW).isEmpty());

        var later = Long.toString(Long.parseLong(parts[1]) + 3600);
        assertTrue("a later expiry", this.downloads.find(parts[0], later, parts[2], NOW).isEmpty());
        assertTrue("another id", this.downloads.find("2", parts[1], parts[2], NOW).isEmpty());
        assertTrue("no number", this.downloads.find(parts[0], "soon", parts[2], NOW).isEmpty());
        assertTrue("no signature", this.downloads.find(parts[0], parts[1], "", NOW).isEmpty());
    }

    @Test
    public void theOldestIsForgottenPastTheMost() {
        var first = this.downloads.urlOf(hello(), NOW);
        String last = null;
        for (int i = 0; i < RemoteDownloads.MAX_OFFERED; i++) {
            last = this.downloads.urlOf(hello(), NOW);
        }
        assertFalse(this.find(first, NOW).isPresent());
        assertTrue(this.find(last, NOW).isPresent());
    }
}
