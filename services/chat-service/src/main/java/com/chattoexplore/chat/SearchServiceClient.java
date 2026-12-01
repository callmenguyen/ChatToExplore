package com.chattoexplore.chat;

import com.chattoexplore.chat.AgentApi.Source;
import com.chattoexplore.chat.AgentApi.ToolFailure;
import com.chattoexplore.chat.AgentApi.WebResult;
import com.chattoexplore.chat.AgentApi.WebSearch;
import com.chattoexplore.protocol.CteClient;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import com.chattoexplore.protocol.ProtocolException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** web_search → search-service over CTE1 (SEARCH_REQ / SEARCH_RES). */
public final class SearchServiceClient implements WebSearch {

    private final String host;
    private final int port;
    private final Duration timeout;
    private final int maxPayload;

    public SearchServiceClient(String host, int port, Duration timeout, int maxPayload) {
        this.host = host;
        this.port = port;
        this.timeout = timeout;
        this.maxPayload = maxPayload;
    }

    @Override
    public WebResult search(String query) throws ToolFailure {
        Frame reply;
        try {
            reply = CteClient.request(host, port, new Frame(MessageType.SEARCH_REQ, UUID.randomUUID(), Map.of("query", query)), maxPayload, timeout);
        } catch (ProtocolException e) {
            throw new ToolFailure("search-service " + e.code() + " at " + host + ":" + port);
        }
        if (reply.type() == MessageType.ERROR) {
            throw new ToolFailure("search-service: " + reply.payload().get("code") + ": " + reply.payload().get("message"));
        }
        if (reply.type() != MessageType.SEARCH_RES || !(reply.payload().get("text") instanceof String text)) {
            throw new ToolFailure("search-service: unexpected reply " + reply.type());
        }
        List<Source> sources = new ArrayList<>();
        if (reply.payload().get("sources") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m && m.get("url") instanceof String url && url.startsWith("http")) {
                    sources.add(new Source(m.get("title") instanceof String t ? t : url, url));
                }
            }
        }
        return new WebResult(text, sources);
    }
}
