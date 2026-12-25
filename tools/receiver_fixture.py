"""Emulator-only SlimProto exercise. The receiver test plays a bundled silent FLAC.
Run on the emulator host, then enter 10.0.2.2 in the app's Roon dialog.
Binds loopback only. No Roon credentials, music library or server are required.
"""
import socket
import struct
import time
from pathlib import Path

def read_exact(peer,n):
    data=bytearray()
    while len(data)<n:
        part=peer.recv(n-len(data))
        if not part:raise EOFError('Receiver closed early')
        data.extend(part)
    return bytes(data)

def send(peer,cmd):
    peer.sendall(struct.pack('>H',len(cmd))+cmd)

def expect(peer,event):
    while True:
        verb=read_exact(peer,4)
        size=struct.unpack('>I',read_exact(peer,4))[0]
        assert size<=65536
        body=read_exact(peer,size)
        key=body[:4] if verb==b'STAT' else verb
        print(key.decode('ascii'),flush=True)
        if key==b'STMn':raise RuntimeError('Playback failed')
        if key==event:return body

def run():
    data=(Path(__file__).resolve().parents[1]/'app/src/main/assets/44100.flac').read_bytes()
    with socket.create_server(('127.0.0.1',3483)) as server, socket.create_server(('127.0.0.1',0)) as audio:
        server.settimeout(120)
        audio.settimeout(15)
        print('Ready for Android emulator',flush=True)
        control,_=server.accept()
        with control:
            control.settimeout(20)
            assert b'MaxSampleRate=192000' in expect(control,b'HELO')
            assert expect(control,b'SETD')==b'\0Route Player\0'
            cmd=bytearray(28)
            cmd[:7]=b'strms1f'
            struct.pack_into('>H',cmd,22,audio.getsockname()[1])
            send(control,cmd+b'GET /silent.flac HTTP/1.0\r\n\r\n')
            stream,_=audio.accept()
            with stream:
                stream.settimeout(10)
                assert stream.recv(4096).startswith(b'GET /silent.flac ')
                stream.sendall(b'HTTP/1.0 200 OK\r\nContent-Length: %d\r\n\r\n'%len(data)+data)
            expect(control,b'STMs')
            time.sleep(.55)
            send(control,b'strmp')
            expect(control,b'STMp')
            time.sleep(1)
            send(control,b'strmu')
            expect(control,b'STMr')
            expect(control,b'STMd')
            expect(control,b'STMu')
            print('Silent receiver stream completed',flush=True)
            time.sleep(2)

if __name__=='__main__':run()
