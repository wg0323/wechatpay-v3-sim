package com.wechatpaysim.notify.security;

import com.wechatpaysim.config.SimProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 回调地址白名单与 SSRF 校验：协议、userinfo、端口、DNS 解析结果 CIDR 与特殊地址检查。
 */
@Slf4j
@Component
public class NotifyUrlGuard {

    private final List<Cidr> allowedCidrs = new ArrayList<>();
    private final List<Integer> allowedPorts;
    private final Set<String> allowHosts = new HashSet<>();

    public NotifyUrlGuard(SimProperties properties) {
        for (String cidr : properties.getNotify().getAllowedCidrs()) {
            allowedCidrs.add(Cidr.parse(cidr));
        }
        for (String host : properties.getNotify().getAllowHosts()) {
            allowHosts.add(host.toLowerCase(Locale.ROOT));
        }
        this.allowedPorts = properties.getNotify().getAllowedPorts();
    }

    /**
     * 校验 notify_url 并返回解析出的地址列表，调用方应固定使用该列表建立连接。
     */
    public List<InetAddress> validate(String url) throws NotifyUrlRejectedException {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new NotifyUrlRejectedException("notify_url 无法解析");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new NotifyUrlRejectedException("仅允许 http/https 协议");
        }
        if (uri.getUserInfo() != null) {
            throw new NotifyUrlRejectedException("notify_url 不允许包含 userinfo");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new NotifyUrlRejectedException("notify_url 缺少主机名");
        }
        int port = uri.getPort();
        if (port == -1) {
            port = "https".equalsIgnoreCase(scheme) ? 443 : 80;
        }
        if (!allowedPorts.contains(port)) {
            throw new NotifyUrlRejectedException("端口不在白名单内: " + port);
        }

        InetAddress[] resolved;
        try {
            resolved = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new NotifyUrlRejectedException("域名解析失败: " + host);
        }
        boolean explicitHost = allowHosts.contains(host.toLowerCase(Locale.ROOT));
        List<InetAddress> result = new ArrayList<>();
        for (InetAddress address : resolved) {
            validateAddress(host, address, explicitHost);
            result.add(address);
        }
        if (result.isEmpty()) {
            throw new NotifyUrlRejectedException("域名未解析到可用地址: " + host);
        }
        return result;
    }

    private void validateAddress(String host, InetAddress address, boolean explicitHost)
            throws NotifyUrlRejectedException {
        if (address.isAnyLocalAddress() || address.isMulticastAddress()) {
            throw new NotifyUrlRejectedException("禁止访问特殊地址: " + address.getHostAddress());
        }
        if (isIpv4MappedIpv6(address)) {
            throw new NotifyUrlRejectedException("禁止访问 IPv4 映射 IPv6 地址: " + address.getHostAddress());
        }
        if (explicitHost) {
            return;
        }
        if (address.isLinkLocalAddress()) {
            throw new NotifyUrlRejectedException("禁止访问特殊地址: " + address.getHostAddress());
        }
        boolean matched = false;
        for (Cidr cidr : allowedCidrs) {
            if (cidr.matches(address)) {
                matched = true;
                break;
            }
        }
        if (!matched) {
            throw new NotifyUrlRejectedException("目标地址不在允许的 CIDR 内: " + host + " -> "
                    + address.getHostAddress());
        }
    }

    private boolean isIpv4MappedIpv6(InetAddress address) {
        if (!(address instanceof Inet6Address)) {
            return false;
        }
        byte[] bytes = address.getAddress();
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return (bytes[10] & 0xFF) == 0xFF && (bytes[11] & 0xFF) == 0xFF;
    }

    private record Cidr(byte[] network, int prefixLength) {

        static Cidr parse(String text) {
            String[] parts = text.trim().split("/");
            try {
                InetAddress address = InetAddress.getByName(parts[0]);
                int prefix = parts.length > 1 ? Integer.parseInt(parts[1]) : address.getAddress().length * 8;
                return new Cidr(address.getAddress(), prefix);
            } catch (UnknownHostException | NumberFormatException e) {
                throw new IllegalArgumentException("无效的 CIDR 配置: " + text, e);
            }
        }

        boolean matches(InetAddress address) {
            byte[] candidate = address.getAddress();
            if (candidate.length != network.length) {
                return false;
            }
            if (network.length == 4 && !(address instanceof Inet4Address)) {
                return false;
            }
            if (network.length == 16 && !(address instanceof Inet6Address)) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (candidate[i] != network[i]) {
                    return false;
                }
            }
            if (remainingBits > 0) {
                int mask = 0xFF << (8 - remainingBits);
                return (candidate[fullBytes] & mask) == (network[fullBytes] & mask);
            }
            return true;
        }
    }
}
