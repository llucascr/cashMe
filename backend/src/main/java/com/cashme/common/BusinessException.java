package com.cashme.common;

/** Regra de negócio violada: vira HTTP 422 com a mensagem para o usuário. */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
