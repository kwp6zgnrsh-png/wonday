package com.wonday.farm.insurance.status;
public class InsuranceStatusException extends RuntimeException {
    public InsuranceStatusException() { super("보험 가입 상태를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요."); }
}
