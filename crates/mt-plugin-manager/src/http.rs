//! 受控 HTTP 能力：只允许公网 HTTPS、逐跳校验重定向、限制超时与响应体。
//!
//! 插件脚本只能传入请求描述，不能直接创建 socket 或读取主程序 Cookie。

use std::collections::BTreeMap;
use std::io::Read;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr, ToSocketAddrs};
use std::time::Duration;

use mt_plugin_protocol::{RpcError, error_codes};
use serde_json::{Map, Value, json};
use url::{Host, Url};

const MAX_HEADERS: usize = 32;
const MAX_HEADER_BYTES: usize = 8 * 1024;
const MAX_BODY_BYTES: usize = 8 * 1024 * 1024;
const MAX_REDIRECTS: usize = 5;

/// 主程序共享的 HTTP 策略。
#[derive(Debug, Clone)]
pub struct HttpPolicy {
    pub timeout: Duration,
    pub max_response_bytes: usize,
    pub max_redirects: usize,
}

impl Default for HttpPolicy {
    fn default() -> Self {
        Self {
            timeout: Duration::from_secs(15),
            max_response_bytes: MAX_BODY_BYTES,
            max_redirects: MAX_REDIRECTS,
        }
    }
}

/// 执行一次受控 HTTP 请求，返回 `{ status, headers, body, url }`。
pub fn execute_http(policy: &HttpPolicy, params: &Value) -> Result<Value, RpcError> {
    let method = params
        .get("method")
        .and_then(Value::as_str)
        .unwrap_or("GET")
        .to_ascii_uppercase();
    if method != "GET" && method != "POST" {
        return Err(RpcError::invalid_request(format!(
            "HTTP method `{method}` is not allowed (only GET / POST)"
        )));
    }
    let url_text = params
        .get("url")
        .and_then(Value::as_str)
        .ok_or_else(|| RpcError::invalid_request("http.request 缺少 url"))?;
    let mut url = Url::parse(url_text)
        .map_err(|err| RpcError::invalid_request(format!("无效 URL：{err}")))?;
    if !url.username().is_empty() || url.password().is_some() {
        return Err(RpcError::invalid_request("URL 不能携带用户名或密码"));
    }

    let mut headers = parse_headers(params.get("headers"))?;
    let mut body = parse_body(params.get("body"));
    if body.is_some()
        && method == "POST"
        && !headers
            .keys()
            .any(|key| key.eq_ignore_ascii_case("content-type"))
        && params.get("body").is_some_and(|value| !value.is_string())
    {
        headers.insert("content-type".to_string(), "application/json".to_string());
    }

    let timeout_ms = params
        .get("timeoutMs")
        .and_then(Value::as_u64)
        .unwrap_or(policy.timeout.as_millis() as u64)
        .clamp(500, policy.timeout.as_millis() as u64);
    let timeout = Duration::from_millis(timeout_ms);
    let follow_redirects = params
        .get("followRedirects")
        .and_then(Value::as_bool)
        .unwrap_or(true);
    let binary_response = params
        .get("responseEncoding")
        .and_then(Value::as_str)
        .is_some_and(|enc| enc.eq_ignore_ascii_case("base64"));

    let mut method = method;
    let mut redirects = 0usize;
    loop {
        validate_public_https_url(&url)?;
        let agent = ureq::AgentBuilder::new()
            .redirects(0)
            // ureq 2.x 的 .timeout() 不覆盖 connect 阶段，默认连接超时是 30s，
            // 会超过 Android 插件宿主桥接的 15s 上限；connect 也必须收紧到同一预算。
            .timeout_connect(timeout)
            .timeout(timeout)
            // DNS 同时返回 AAAA/A 时优先 IPv4：部分网络到 IPv6 地址会黑洞，
            // ureq 按返回顺序逐个 connect 且共用总预算，先试 IPv6 会把整个超时耗尽，
            // 导致本可直连的网易云/音源接口全部“请求超时”。
            .resolver(resolve_ipv4_first)
            .build();

        let response = send_request(&agent, &method, &url, &headers, body.as_deref())?;
        let status = response.status();
        if matches!(status, 301 | 302 | 303 | 307 | 308) && follow_redirects {
            redirects += 1;
            if redirects > policy.max_redirects {
                return Err(RpcError::new(
                    error_codes::INVALID_RESPONSE,
                    "HTTP 重定向次数超过上限",
                ));
            }
            let location = response.header("location").ok_or_else(|| {
                RpcError::new(error_codes::INVALID_RESPONSE, "重定向缺少 Location")
            })?;
            let next = url
                .join(location)
                .map_err(|err| RpcError::invalid_request(format!("无效重定向地址：{err}")))?;
            url = next;
            if method == "POST" && !matches!(status, 307 | 308) {
                method = "GET".to_string();
                body = None;
                headers.remove("content-type");
            }
            continue;
        }

        let response_headers = collect_headers(&response);
        let mut reader = response
            .into_reader()
            .take((policy.max_response_bytes + 1) as u64);
        let mut bytes = Vec::new();
        reader.read_to_end(&mut bytes).map_err(|err| {
            RpcError::new(error_codes::HOST_ERROR, format!("读取响应失败：{err}"))
        })?;
        if bytes.len() > policy.max_response_bytes {
            return Err(RpcError::new(
                error_codes::INVALID_RESPONSE,
                "HTTP 响应体超过上限",
            ));
        }
        let body_text = String::from_utf8_lossy(&bytes).into_owned();
        let mut reply = json!({
            "status": status,
            "headers": response_headers,
            "body": body_text,
            "url": url.as_str(),
        });
        if binary_response {
            reply["bodyBase64"] = Value::String(base64_encode(&bytes));
        }
        return Ok(reply);
    }
}

/// DNS 解析结果优先排列 IPv4，避免 IPv6 不可达时占满整次请求的超时预算。
fn resolve_ipv4_first(netloc: &str) -> std::io::Result<Vec<SocketAddr>> {
    let mut addrs: Vec<SocketAddr> = netloc.to_socket_addrs()?.collect();
    addrs.sort_by_key(|addr| u8::from(addr.is_ipv6()));
    Ok(addrs)
}

fn send_request(
    agent: &ureq::Agent,
    method: &str,
    url: &Url,
    headers: &BTreeMap<String, String>,
    body: Option<&str>,
) -> Result<ureq::Response, RpcError> {
    let mut request = if method == "POST" {
        agent.post(url.as_str())
    } else {
        agent.get(url.as_str())
    };
    for (name, value) in headers {
        request = request.set(name, value);
    }
    let result = if method == "POST" {
        match body {
            Some(body) => request.send_string(body),
            None => request.send_string(""),
        }
    } else {
        request.call()
    };
    match result {
        Ok(response) => Ok(response),
        Err(ureq::Error::Status(_, response)) => Ok(response),
        Err(ureq::Error::Transport(err)) => Err(RpcError::new(
            error_codes::HOST_ERROR,
            format!("网络请求失败：{err}"),
        )),
    }
}

fn parse_headers(value: Option<&Value>) -> Result<BTreeMap<String, String>, RpcError> {
    let mut headers = BTreeMap::new();
    let Some(object) = value.and_then(Value::as_object) else {
        return Ok(headers);
    };
    if object.len() > MAX_HEADERS {
        return Err(RpcError::invalid_request("请求头数量超过上限"));
    }
    let mut total_bytes = 0usize;
    for (name, value) in object {
        let value = value
            .as_str()
            .ok_or_else(|| RpcError::invalid_request("请求头值必须是字符串"))?;
        let lower = name.to_ascii_lowercase();
        if lower.is_empty()
            || !lower
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.'))
        {
            return Err(RpcError::invalid_request(format!("请求头名称无效：{name}")));
        }
        if matches!(
            lower.as_str(),
            "host"
                | "content-length"
                | "connection"
                | "transfer-encoding"
                | "upgrade"
                | "proxy-authorization"
        ) {
            return Err(RpcError::invalid_request(format!("禁止设置请求头：{name}")));
        }
        if value.contains('\r') || value.contains('\n') || value.contains('\0') {
            return Err(RpcError::invalid_request(format!(
                "请求头值包含非法字符：{name}"
            )));
        }
        total_bytes += name.len() + value.len();
        if total_bytes > MAX_HEADER_BYTES {
            return Err(RpcError::invalid_request("请求头总大小超过上限"));
        }
        headers.insert(lower, value.to_string());
    }
    Ok(headers)
}

fn parse_body(value: Option<&Value>) -> Option<String> {
    match value {
        None | Some(Value::Null) => None,
        Some(Value::String(text)) => Some(text.clone()),
        Some(other) => Some(other.to_string()),
    }
}

fn collect_headers(response: &ureq::Response) -> Map<String, Value> {
    let mut headers = Map::new();
    for name in response.headers_names() {
        let values = response.all(&name);
        if values.is_empty() {
            continue;
        }
        // Set-Cookie 可能有多个，用换行拼接，插件侧按行解析；其余头以逗号合并。
        let joined = if name.eq_ignore_ascii_case("set-cookie") {
            values.join("\n")
        } else {
            values.join(", ")
        };
        headers.insert(name.to_ascii_lowercase(), Value::String(joined));
    }
    headers
}

fn base64_encode(bytes: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(bytes.len().div_ceil(3) * 4);
    for chunk in bytes.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = *chunk.get(1).unwrap_or(&0) as u32;
        let b2 = *chunk.get(2).unwrap_or(&0) as u32;
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(TABLE[((n >> 18) & 63) as usize] as char);
        out.push(TABLE[((n >> 12) & 63) as usize] as char);
        out.push(if chunk.len() > 1 {
            TABLE[((n >> 6) & 63) as usize] as char
        } else {
            '='
        });
        out.push(if chunk.len() > 2 {
            TABLE[(n & 63) as usize] as char
        } else {
            '='
        });
    }
    out
}

/// 校验 URL 为公网 HTTPS 地址；DNS 解析结果中任一非公网地址都会拒绝。
pub fn validate_public_https_url(url: &Url) -> Result<(), RpcError> {
    if url.scheme() != "https" {
        return Err(RpcError::new(
            error_codes::PERMISSION_DENIED,
            "只允许 HTTPS 请求",
        ));
    }
    let Some(host) = url.host() else {
        return Err(RpcError::invalid_request("URL 缺少主机名"));
    };
    let port = url.port_or_known_default().unwrap_or(443);
    match host {
        Host::Ipv4(ip) => validate_ip(IpAddr::V4(ip)),
        Host::Ipv6(ip) => validate_ip(IpAddr::V6(ip)),
        Host::Domain(domain) => {
            let lower = domain.to_ascii_lowercase();
            if lower == "localhost"
                || lower.ends_with(".localhost")
                || lower.ends_with(".local")
                || lower.ends_with(".internal")
                || lower.ends_with(".home.arpa")
            {
                return Err(RpcError::new(
                    error_codes::PERMISSION_DENIED,
                    "禁止访问本机或内网域名",
                ));
            }
            let addrs: Vec<_> = (lower.as_str(), port)
                .to_socket_addrs()
                .map_err(|err| {
                    RpcError::new(error_codes::HOST_ERROR, format!("域名解析失败：{err}"))
                })?
                .collect();
            if addrs.is_empty() {
                return Err(RpcError::new(error_codes::HOST_ERROR, "域名没有可用地址"));
            }
            for addr in addrs {
                // VPN 的 TUN/fake-IP 模式（如 Clash）会把公网域名解析到 198.18.0.0/15
                // 或 fc00::/18，再由代理接管连接。仅对域名解析结果放行这两个 fake-IP 段；
                // 直接访问这些 IP 字面量仍然按非公网地址拒绝，避免绕过 SSRF 防护。
                if is_vpn_fake_ip(addr.ip()) {
                    continue;
                }
                validate_ip(addr.ip())?;
            }
            Ok(())
        }
    }
}

/// VPN TUN/fake-IP 保留段：198.18.0.0/15（Clash 等默认 fake-ip-range）与 fc00::/18。
fn is_vpn_fake_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => {
            let octets = v4.octets();
            octets[0] == 198 && (18..=19).contains(&octets[1])
        }
        IpAddr::V6(v6) => {
            let segments = v6.segments();
            segments[0] == 0xfc00 && segments[1] <= 0x3fff
        }
    }
}

fn validate_ip(ip: IpAddr) -> Result<(), RpcError> {
    if is_public_ip(ip) {
        Ok(())
    } else {
        Err(RpcError::new(
            error_codes::PERMISSION_DENIED,
            format!("禁止访问非公网地址：{ip}"),
        ))
    }
}

/// 判断地址是否可公开路由；保留、私网、回环、链路本地、组播都视为不可访问。
pub fn is_public_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => is_public_ipv4(v4),
        IpAddr::V6(v6) => is_public_ipv6(v6),
    }
}

fn is_public_ipv4(ip: Ipv4Addr) -> bool {
    if ip.is_private()
        || ip.is_loopback()
        || ip.is_link_local()
        || ip.is_broadcast()
        || ip.is_documentation()
        || ip.is_unspecified()
        || ip.is_multicast()
    {
        return false;
    }
    let octets = ip.octets();
    // 0.0.0.0/8、100.64.0.0/10 CGNAT、198.18.0.0/15 基准测试、240.0.0.0/4 保留。
    !(octets[0] == 0
        || (octets[0] == 100 && (64..=127).contains(&octets[1]))
        || (octets[0] == 198 && (18..=19).contains(&octets[1]))
        || octets[0] >= 240)
}

fn is_public_ipv6(ip: Ipv6Addr) -> bool {
    if ip.is_loopback()
        || ip.is_unspecified()
        || ip.is_unique_local()
        || ip.is_unicast_link_local()
        || ip.is_multicast()
    {
        return false;
    }
    if let Some(v4) = ip.to_ipv4_mapped() {
        return is_public_ipv4(v4);
    }
    let segments = ip.segments();
    // 2001:db8::/32 文档地址、fc00::/7 已由 is_unique_local 覆盖。
    !(segments[0] == 0x2001 && segments[1] == 0x0db8)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn url(text: &str) -> Url {
        Url::parse(text).unwrap()
    }

    #[test]
    fn rejects_non_https_and_private_targets() {
        assert_eq!(
            validate_public_https_url(&url("http://example.com"))
                .unwrap_err()
                .code,
            error_codes::PERMISSION_DENIED
        );
        for blocked in [
            "https://localhost/",
            "https://127.0.0.1/",
            "https://10.0.0.1/",
            "https://192.168.1.10/",
            "https://169.254.169.254/latest/meta-data",
            "https://[::1]/",
            "https://[fd00::1]/",
            "https://[fe80::1]/",
            "https://0.0.0.0/",
            "https://100.64.0.1/",
            "https://198.18.0.52/",
        ] {
            let err = validate_public_https_url(&url(blocked)).unwrap_err();
            assert_eq!(err.code, error_codes::PERMISSION_DENIED, "url: {blocked}");
        }
    }

    #[test]
    fn public_ip_classification() {
        assert!(is_public_ip("93.184.216.34".parse().unwrap()));
        assert!(is_public_ip("1.1.1.1".parse().unwrap()));
        assert!(!is_public_ip("198.18.0.1".parse().unwrap()));
        assert!(!is_public_ip("fe80::1".parse().unwrap()));
        assert!(!is_public_ip("2001:db8::1".parse().unwrap()));
        assert!(is_public_ip("2606:4700:4700::1111".parse().unwrap()));
        assert!(is_vpn_fake_ip("198.18.0.52".parse().unwrap()));
        assert!(is_vpn_fake_ip("198.19.255.254".parse().unwrap()));
        assert!(is_vpn_fake_ip("fc00::1".parse().unwrap()));
        assert!(!is_vpn_fake_ip("198.20.0.1".parse().unwrap()));
        assert!(!is_vpn_fake_ip("fc00:4000::1".parse().unwrap()));
    }

    #[test]
    fn rejects_unsupported_method_and_forbidden_headers() {
        let policy = HttpPolicy::default();
        let err = execute_http(
            &policy,
            &json!({ "method": "DELETE", "url": "https://example.com" }),
        )
        .unwrap_err();
        assert_eq!(err.code, error_codes::INVALID_REQUEST);

        let err = execute_http(
            &policy,
            &json!({
                "method": "GET",
                "url": "https://example.com",
                "headers": { "Host": "evil.test" }
            }),
        )
        .unwrap_err();
        assert_eq!(err.code, error_codes::INVALID_REQUEST);

        let err = execute_http(
            &policy,
            &json!({
                "method": "GET",
                "url": "https://example.com",
                "headers": { "X-Test": "bad\r\nInjected: 1" }
            }),
        )
        .unwrap_err();
        assert_eq!(err.code, error_codes::INVALID_REQUEST);
    }
}
