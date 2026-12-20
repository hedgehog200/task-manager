//! tasktrek-pc: поиск сервера телефона в LAN (синхронный std::net, без зависимостей).
use std::io::{Read, Write};
use std::net::{Ipv4Addr, SocketAddr, TcpStream};
use std::sync::mpsc;
use std::time::Duration;

/// Кандидаты: шлюз/подсеть LAN-интерфейса (192.168.*), без виртуальных адаптеров.
fn subnet_base() -> Option<String> {
    let ip = super::lan_ip()?;
    let parts: Vec<&str> = ip.split('.').collect();
    if parts.len() == 4 {
        Some(format!("{}.{}.{}", parts[0], parts[1], parts[2]))
    } else {
        None
    }
}

fn probe(addr: SocketAddr) -> Option<String> {
    let mut s = TcpStream::connect_timeout(&addr, Duration::from_millis(400)).ok()?;
    s.set_read_timeout(Some(Duration::from_millis(400))).ok()?;
    s.write_all(b"GET /api/discover HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n").ok()?;
    let mut buf = [0u8; 2048];
    let n = s.read(&mut buf).ok()?;
    let body = String::from_utf8_lossy(&buf[..n]);
    // Телефон отвечает name=tasktrek-phone, ПК-сервер — tasktrek-pc.
    if body.contains("tasktrek-phone") {
        Some(format!("http://{}:{}", addr.ip(), addr.port()))
    } else {
        None
    }
}

/// Параллельный поиск телефона в подсети (до 254 адресов, ~0.5c).
pub fn discover_phone(timeout_ms: u64) -> Option<String> {
    let base = subnet_base()?;
    let (tx, rx) = mpsc::channel();
    let mut count = 0;
    for host in 1..=254u8 {
        let ip: Ipv4Addr = format!("{base}.{host}").parse().ok()?;
        let tx = tx.clone();
        std::thread::spawn(move || {
            if let Some(url) = probe(SocketAddr::new(std::net::IpAddr::V4(ip), 8080)) {
                let _ = tx.send(url);
            }
        });
        count += 1;
    }
    drop(tx);
    let _ = count;
    rx.recv_timeout(Duration::from_millis(timeout_ms)).ok()
}
