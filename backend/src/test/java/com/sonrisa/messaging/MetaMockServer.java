package com.sonrisa.messaging;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Local stand-in for Meta's Graph API. No network beyond loopback and no real credentials. */
public final class MetaMockServer {

	public record Call(String method, String path, String authorization, String body) {
	}

	public record Reply(int status, String body, long delayMillis) {
		public static Reply json(int status, String body) {
			return new Reply(status, body, 0);
		}
	}

	private final HttpServer server;
	private final AtomicInteger ids = new AtomicInteger();
	private final List<Call> calls = new CopyOnWriteArrayList<>();
	private volatile Function<Call, Reply> responder = c -> okSend();

	public MetaMockServer() {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		server.setExecutor(Executors.newCachedThreadPool());
		server.createContext("/", this::handle);
		server.start();
	}

	public String baseUrl() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	public List<Call> calls() {
		return calls;
	}

	public void reset() {
		calls.clear();
		responder = c -> okSend();
	}

	public void respond(Function<Call, Reply> responder) {
		this.responder = responder;
	}

	public Reply okSend() {
		return Reply.json(200, "{\"messaging_product\":\"whatsapp\",\"contacts\":[{\"input\":\"573000000000\",\"wa_id\":\"573000000000\"}],"
				+ "\"messages\":[{\"id\":\"wamid.TEST" + ids.incrementAndGet() + "\"}]}");
	}

	public void stop() {
		server.stop(0);
	}

	private void handle(HttpExchange ex) throws IOException {
		String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		Call call = new Call(ex.getRequestMethod(), ex.getRequestURI().toString(), ex.getRequestHeaders().getFirst("Authorization"), body);
		calls.add(call);
		Reply reply = responder.apply(call);
		try {
			if (reply.delayMillis() > 0) {
				Thread.sleep(reply.delayMillis());
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		byte[] out = reply.body().getBytes(StandardCharsets.UTF_8);
		try {
			ex.getResponseHeaders().add("Content-Type", "application/json");
			ex.sendResponseHeaders(reply.status(), out.length == 0 ? -1 : out.length);
			if (out.length > 0) {
				ex.getResponseBody().write(out);
			}
		}
		catch (IOException ignored) {
			// the client may have given up (timeout test)
		}
		finally {
			ex.close();
		}
	}
}
