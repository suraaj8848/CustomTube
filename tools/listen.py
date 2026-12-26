"""Passes the test phone's traffic on and writes down only the names of the servers. Usage: listen.py logfile"""
import socket, sys, threading
log = open(sys.argv[1], "a", buffering=1)
def pump(a, b):
    try:
        while d := a.recv(65536): b.sendall(d)
    except OSError: pass
    finally:
        for s in (a, b):
            try: s.shutdown(socket.SHUT_RDWR)
            except OSError: pass
def serve(c):
    try:
        head = b""
        while b"\r\n\r\n" not in head:
            d = c.recv(65536)
            if not d: return
            head += d
        verb, where, _ = head.split(b"\r\n", 1)[0].decode().split(" ", 2)
        if verb == "CONNECT": host, port = where.rsplit(":", 1)
        else:
            host = where.split("/")[2]; host, port = host.split(":") if ":" in host else (host, "80")
        log.write(host + "\n"); up = socket.create_connection((host, int(port)), 10); up.settimeout(None)
        if verb == "CONNECT": c.sendall(b"HTTP/1.1 200 OK\r\n\r\n")
        else: up.sendall(head)
        threading.Thread(target=pump, args=(up, c), daemon=True).start(); pump(c, up)
    except (OSError, ValueError): c.close()
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.1", 8899)); s.listen(200)
while True: threading.Thread(target=serve, args=(s.accept()[0],), daemon=True).start()
