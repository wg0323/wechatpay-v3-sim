package com.wechatpaysim.protocol.exception;

import lombok.Getter;

@Getter
public class ProtocolException extends RuntimeException {

    private final int status;
    private final String code;
    private final Object detail;

    public ProtocolException(int status, String code, String message) {
        this(status, code, message, null);
    }

    public ProtocolException(int status, String code, String message, Object detail) {
        super(message);
        this.status = status;
        this.code = code;
        this.detail = detail;
    }
}
