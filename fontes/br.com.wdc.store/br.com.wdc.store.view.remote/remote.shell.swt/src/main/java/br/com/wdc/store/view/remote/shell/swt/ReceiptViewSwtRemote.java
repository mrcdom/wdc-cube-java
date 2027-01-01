package br.com.wdc.store.view.remote.shell.swt;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.store.presentation.presenter.restricted.receipt.ReceiptScope;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptForm;
import br.com.wdc.store.presentation.presenter.restricted.receipt.structs.ReceiptItem;
import br.com.wdc.store.view.remote.shell.swt.contract.ViewContract;
import br.com.wdc.store.view.remote.shell.swt.contract.presenter.restricted.receipt.ReceiptScopeContract;
import br.com.wdc.store.view.swt.SwtApp;
import br.com.wdc.store.view.swt.impl.ReceiptViewSwt;

class ReceiptViewSwtRemote extends ReceiptViewSwt {
	
	public static final String CID = ReceiptScopeContract.ReceiptEmitter.CLASS_ID;

	private static final Log LOG = Log.getLogger(ReceiptViewSwtRemote.class);

	final String vsid;
	final RemoteViewContext ctx;
	final ViewContract.EventSink sink;
	final ReceiptScopeContract.ReceiptEmitter send;
	/** The downloads already fetched: each is saved once. */
	private final Set<String> fetched = new HashSet<>();

	ReceiptViewSwtRemote(SwtApp app, String vsid, RemoteViewContext ctx) {
		super(app);
		this.vsid = vsid;
		this.ctx = ctx;
		this.sink = ctx.sink(vsid);
		this.send = new ReceiptScopeContract.ReceiptEmitter(this.sink);
		this.scopeSupplier = this::scopeSupplierImpl;
		this.onOpenProducts = this::callOnOpenProducts;
		this.onDownload = this.send::onDownload;
		this.takeDownload = this::fetchDownload;
	}

	/** Fetches a download the host offers, off the UI thread, then asks where to save it. */
	private void fetchDownload() {
		var s = this.ctx.scope(this.vsid);
		var download = s != null ? new ReceiptScopeContract.ReceiptState(s.values()).download() : null;
		var url = download != null ? this.ctx.downloadUrl(download.json()) : null;
		if (url == null || !this.fetched.add(url)) {
			return;
		}
		var name = download.name() != null ? download.name() : "download";
		var display = this.element.getDisplay();
		Thread.ofVirtual().start(() -> {
			try (var http = HttpClient.newHttpClient()) {
				var answer = http.send(HttpRequest.newBuilder(URI.create(url)).build(),
						HttpResponse.BodyHandlers.ofByteArray());
				if (answer.statusCode() == 200 && !display.isDisposed()) {
					display.asyncExec(() -> safeAction("receipt.saveAs", () -> saveAs(name, answer.body())));
				}
			} catch (Exception e) {
				LOG.warn("The receipt could not be fetched: {}", e.toString());
			}
		});
	}

	private void callOnOpenProducts() {
		this.send.onOpenProducts();
	}

	private ReceiptScope scopeSupplierImpl() {
		var s = this.ctx.scope(this.vsid);
		if (s == null) {
			return null;
		}
		var state = new ReceiptScopeContract.ReceiptState(s.values());
		var scope = new ReceiptScope();
		scope.notifySuccess.set(Boolean.TRUE.equals(state.notifySuccess()));
		// A receipt is drawn even when the host sent none: no day, and a total of zero
		var raw = state.receipt();
		var date = raw != null ? raw.date() : null;
		var total = raw != null ? raw.total() : null;
		var rawItems = raw != null ? raw.items() : null;
		var form = new ReceiptForm();
		form.date = date != null ? LocalDate.parse(date) : null;
		form.total = total != null ? total : 0.0;
		if (rawItems != null) {
			var items = new ArrayList<ReceiptItem>(rawItems.size());
			for (var ri : rawItems) {
				var item = new ReceiptItem();
				item.description = ri.description();
				item.value = ri.value();
				item.quantity = ri.quantity();
				items.add(item);
			}
			form.items = items;
		}
		scope.receipt.set(form);
		return scope;
	}
}
