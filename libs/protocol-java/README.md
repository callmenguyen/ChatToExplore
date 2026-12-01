# protocol-java

Java 21 codec, virtual-thread TCP server, and synchronous client helpers for the CTE1 protocol (`docs/protocol.md`).

## Usage

### Encode and decode frames

```java
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.FrameCodec;
import com.chattoexplore.protocol.MessageType;
import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.UUID;

Frame frame = new Frame(MessageType.SEARCH_REQ, UUID.randomUUID(), Map.of("query", "Lê Lợi"));
byte[] wire = FrameCodec.encode(frame, 65536);
Frame decoded = FrameCodec.read(new ByteArrayInputStream(wire), 65536);
```

### Server

```java
import com.chattoexplore.protocol.CteServer;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import java.util.List;
import java.util.Map;

try (CteServer server = CteServer.start("127.0.0.1", 9000, 65536, (frame, send) -> {
    if (frame.type() == MessageType.SEARCH_REQ) {
        send.accept(new Frame(
                MessageType.SEARCH_RES,
                frame.requestId(),
                Map.of("text", "...", "sources", List.of())));
    }
})) {
    int port = server.port();
}
```

### Client

```java
import com.chattoexplore.protocol.CteClient;
import com.chattoexplore.protocol.Frame;
import com.chattoexplore.protocol.MessageType;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

Frame pong = CteClient.request(
        "127.0.0.1", 9000, new Frame(MessageType.PING, UUID.randomUUID(), Map.of()), 65536, Duration.ofSeconds(5));

CteClient.stream(
        "127.0.0.1",
        9000,
        new Frame(MessageType.CHAT_SUBMIT, UUID.randomUUID(), Map.of("username", "u", "text", "hi", "history", List.of())),
        65536,
        Duration.ofSeconds(10),
        frame -> System.out.println(frame.type() + " " + frame.payload()));
```
