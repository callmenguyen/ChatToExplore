"""Threaded TCP server and synchronous client helpers for CTE1."""

from __future__ import annotations

import logging
import socket
import threading
import uuid
from collections.abc import Callable, Iterator
from typing import Any

from .codec import Frame, MessageType, ProtocolError, encode, read_frame

_LOG = logging.getLogger(__name__)
_ZERO_UUID = uuid.UUID(int=0)

Handler = Callable[[Frame, Callable[[Frame], None]], None]


class Server:
    """Background threaded TCP server for CTE1 frames."""

    def __init__(self, sock: socket.socket, max_payload: int, handler: Handler) -> None:
        self._sock = sock
        self._max_payload = max_payload
        self._handler = handler
        self._closed = threading.Event()
        self.port: int = sock.getsockname()[1]
        self._accept_thread = threading.Thread(target=self._accept_loop, daemon=True)
        self._accept_thread.start()

    def _accept_loop(self) -> None:
        while not self._closed.is_set():
            try:
                conn, _addr = self._sock.accept()
            except OSError:
                if self._closed.is_set():
                    break
                continue
            t = threading.Thread(target=self._serve_conn, args=(conn,), daemon=True)
            t.start()

    def _serve_conn(self, conn: socket.socket) -> None:
        write_lock = threading.Lock()

        def send(out_frame: Frame) -> None:
            data = encode(out_frame, self._max_payload)
            with write_lock:
                conn.sendall(data)

        try:
            with conn, conn.makefile("rb") as rfile:
                while not self._closed.is_set():
                    try:
                        frame = read_frame(rfile, self._max_payload)
                    except ProtocolError as exc:
                        if exc.code != "truncated":
                            rid = exc.request_id if exc.request_id is not None else _ZERO_UUID
                            try:
                                send(
                                    Frame(
                                        MessageType.ERROR,
                                        rid,
                                        {"code": exc.code, "message": str(exc)},
                                    )
                                )
                            except OSError:
                                pass
                        break
                    except OSError:
                        break

                    if frame is None:
                        break

                    if frame.type == MessageType.PING:
                        send(Frame(MessageType.PONG, frame.request_id, {}))
                        continue

                    try:
                        self._handler(frame, send)
                    except Exception:
                        _LOG.exception("Unhandled exception in CTE1 handler for %s", frame.request_id)
                        try:
                            send(
                                Frame(
                                    MessageType.ERROR,
                                    frame.request_id,
                                    {"code": "internal", "message": "internal server error"},
                                )
                            )
                        except OSError:
                            pass
                        break
        except OSError:
            pass

    def close(self) -> None:
        """Stop accepting connections and close the listening socket."""
        if not self._closed.is_set():
            self._closed.set()
            try:
                self._sock.close()
            except OSError:
                pass
            self._accept_thread.join(timeout=2.0)


def serve(host: str, port: int, max_payload: int, handler: Handler) -> Server:
    """Start a background threaded CTE1 TCP server."""
    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind((host, port))
    sock.listen(128)
    return Server(sock, max_payload, handler)


def _connect_and_send(host: str, port: int, frame: Frame, max_payload: int, timeout: float) -> tuple[socket.socket, Any]:
    wire = encode(frame, max_payload)
    try:
        sock = socket.create_connection((host, port), timeout=timeout)
    except (TimeoutError, socket.timeout) as exc:
        raise ProtocolError("timeout", f"connect timed out: {exc}") from exc
    except OSError as exc:
        raise ProtocolError("unavailable", f"connect failed: {exc}") from exc

    try:
        sock.settimeout(timeout)
        sock.sendall(wire)
        rfile = sock.makefile("rb")
        return sock, rfile
    except (TimeoutError, socket.timeout) as exc:
        sock.close()
        raise ProtocolError("timeout", f"send timed out: {exc}") from exc
    except OSError as exc:
        sock.close()
        raise ProtocolError("unavailable", f"send failed: {exc}") from exc


def request(host: str, port: int, frame: Frame, max_payload: int, timeout: float) -> Frame:
    """Send a single request frame and read one reply frame."""
    sock, rfile = _connect_and_send(host, port, frame, max_payload, timeout)
    try:
        reply = read_frame(rfile, max_payload)
        if reply is None:
            raise ProtocolError("truncated", "connection closed before reply")
        return reply
    except (TimeoutError, socket.timeout) as exc:
        raise ProtocolError("timeout", f"read timed out: {exc}") from exc
    except OSError as exc:
        raise ProtocolError("unavailable", f"read failed: {exc}") from exc
    finally:
        try:
            rfile.close()
        finally:
            sock.close()


def stream(host: str, port: int, frame: Frame, max_payload: int, timeout: float) -> Iterator[Frame]:
    """Send a frame and yield reply frames until CHAT_DONE or ERROR (inclusive)."""
    sock, rfile = _connect_and_send(host, port, frame, max_payload, timeout)
    try:
        while True:
            try:
                reply = read_frame(rfile, max_payload)
            except (TimeoutError, socket.timeout) as exc:
                raise ProtocolError("timeout", f"read timed out: {exc}") from exc
            except OSError as exc:
                raise ProtocolError("unavailable", f"read failed: {exc}") from exc

            if reply is None:
                raise ProtocolError("truncated", "stream ended before CHAT_DONE or ERROR")
            yield reply
            if reply.type in (MessageType.CHAT_DONE, MessageType.ERROR):
                break
    finally:
        try:
            rfile.close()
        finally:
            sock.close()
