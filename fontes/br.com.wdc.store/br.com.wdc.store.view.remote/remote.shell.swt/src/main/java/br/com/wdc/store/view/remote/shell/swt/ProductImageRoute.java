package br.com.wdc.store.view.remote.shell.swt;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import br.com.wdc.store.view.swt.util.ProductImageCache;

/**
 * The product images from the backend's image route, {@code GET /image/product/{productId}.png}, as a browser reads
 * them: each image is asked again on every use with the {@code ETag} kept for it, and a {@code 304} answers the bytes
 * kept. {@code 204} (no image) and {@code 404} (no such product) are no image.
 */
final class ProductImageRoute implements ProductImageCache.Source {

	private static final int KEPT = 64;

	private record Kept(String etag, byte[] bytes) {
	}

	private final URI base;

	private final HttpClient http = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.build();

	private final Map<Long, Kept> kept = new LinkedHashMap<>(16, 0.75f, true) {

		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<Long, Kept> eldest) {
			return this.size() > KEPT;
		}
	};

	/** @param base the backend's address, without a trailing slash */
	ProductImageRoute(URI base) {
		this.base = base;
	}

	@Override
	public byte[] imageOf(long productId) {
		Kept known;
		synchronized (this.kept) {
			known = this.kept.get(productId);
		}
		var request = HttpRequest.newBuilder(URI.create(this.base + "/image/product/" + productId + ".png"))
				.timeout(Duration.ofSeconds(30))
				.GET();
		if (known != null) {
			request.header("If-None-Match", known.etag());
		}
		HttpResponse<byte[]> response;
		try {
			response = this.http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
		} catch (IOException caught) {
			throw new UncheckedIOException(caught);
		} catch (InterruptedException caught) {
			Thread.currentThread()
					.interrupt();
			throw new IllegalStateException("Interrupted while reading the image of product " + productId, caught);
		}
		switch (response.statusCode()) {
		case 200 -> {
			var etag = response.headers()
					.firstValue("ETag")
					.orElse(null);
			synchronized (this.kept) {
				if (etag != null) {
					this.kept.put(productId, new Kept(etag, response.body()));
				} else {
					this.kept.remove(productId);
				}
			}
			return response.body();
		}
		case 304 -> {
			if (known == null) {
				throw new IllegalStateException("The image route answered 304 to a request with no ETag");
			}
			return known.bytes();
		}
		case 204, 404 -> {
			synchronized (this.kept) {
				this.kept.remove(productId);
			}
			return null;
		}
		default -> throw new IllegalStateException(
				"The image route answered " + response.statusCode() + " for product " + productId);
		}
	}
}
