package com.wonday.wonbankapi.fx;

public class FxException extends RuntimeException {
    final int status;
    final String code;
    public FxException(int status, String code, String message) { super(message); this.status = status; this.code = code; }
}
