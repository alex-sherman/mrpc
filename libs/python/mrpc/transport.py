from __future__ import print_function
from threading import Thread, Event
import ipaddress
import re
import socket
import subprocess
import sys
from .message import Message
import uuid
from .path import Path


def _detect_broadcast():
    if sys.platform != "win32":
        return "255.255.255.255"

    local_ip = None
    probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        probe.connect(("8.8.8.8", 80))
        local_ip = probe.getsockname()[0]
    except OSError:
        return "255.255.255.255"
    finally:
        probe.close()

    try:
        out = subprocess.check_output(
            ["ipconfig"],
            text=True,
            errors="ignore",
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        ip_pattern = re.compile(r"IPv4 Address[.\s]*:\s*" + re.escape(local_ip) + r"(?:\D|$)")
        mask_pattern = re.compile(r"Subnet Mask[.\s]*:\s*(\d+\.\d+\.\d+\.\d+)")
        matched_ip = False
        for line in out.splitlines():
            if ip_pattern.search(line):
                matched_ip = True
            elif matched_ip:
                m = mask_pattern.search(line)
                if m:
                    iface = ipaddress.IPv4Interface("{}/{}".format(local_ip, m.group(1)))
                    return str(iface.network.broadcast_address)
    except Exception:
        pass

    addr = ipaddress.IPv4Address(local_ip)
    if addr.is_private:
        return str(ipaddress.IPv4Interface("{}/24".format(local_ip)).network.broadcast_address)
    return "255.255.255.255"


class TransportThread(Thread):
    def __init__(self, recv, closing, node):
        Thread.__init__(self)
        self.daemon = True
        self.recv = recv
        self.closing = closing
        self.node = node

    def run(self):
        while not self.closing.is_set():
            try:
                msg = self.recv()
                if self.closing.is_set():
                    break
                if msg is not None:
                    self.node.on_recv(msg)
                else:
                    print("Message failed to parse")
            except socket.timeout:
                continue
            except OSError:
                if self.closing.is_set():
                    break
                self.close()
                raise
            except Exception:
                self.close()
                raise

    def close(self):
        if self.closing.is_set(): return
        self.closing.set()

    def __del__(self):
        self.close()

class SocketTransport(object):
    def __init__(self, node, local_port = 50123, host = '0.0.0.0', remote_port = 50123,
                    timeout = 1, reuseaddr = True, broadcast = None):
        self.closing = Event()
        self.socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.socket.settimeout(timeout)
        self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        if reuseaddr:
            self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.socket.bind((host, local_port))
        self.remote_port = remote_port
        self.known_guids = {}
        self.broadcast = broadcast if broadcast else _detect_broadcast()
        self.thread = TransportThread(self.recv, self.closing, node)
        self.thread.start()

    def recv(self):
        while not self.closing.is_set():
            try:
                msg_bytes, address = self.socket.recvfrom(4096)
                msg = Message.from_bytes(msg_bytes)
                if msg != None and msg.is_valid:
                    guid = uuid.UUID(msg.src)
                    self.known_guids[guid] = address
                return msg
            except socket.timeout:
                continue
            except OSError:
                if self.closing.is_set():
                    return None
                raise
            except Exception as e:
                print("An error occured: {0}".format(e))
        return None

    def send(self, message, dst_guids = None):
        if dst_guids:
            targets = []
            for raw_guid in dst_guids:
                try:
                    parsed = uuid.UUID(str(raw_guid))
                except ValueError:
                    continue
                if parsed in self.known_guids:
                    addr = self.known_guids[parsed]
                    if addr not in targets:
                        targets.append(addr)
            if targets:
                for addr in targets:
                    self.socket.sendto(message.bytes, addr)
                return

        socket_dst = (self.broadcast, self.remote_port)
        dst = Path(message.dst)
        if dst.guid and dst.guid in self.known_guids:
            socket_dst = self.known_guids[dst.guid]
        self.socket.sendto(message.bytes, socket_dst)

    def close(self):
        if self.closing.is_set():
            return
        self.closing.set()
        try:
            self.socket.close()
        except OSError:
            pass
