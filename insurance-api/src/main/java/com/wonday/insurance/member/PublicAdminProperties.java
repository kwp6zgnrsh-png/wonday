package com.wonday.insurance.member;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 팀 프로젝트의 공개 관리자 운영 모드. 활성화 시 방문자에게 실제 ADMIN 세션을 제공한다. */
@ConfigurationProperties("insurance.admin-public")
public record PublicAdminProperties(boolean enabled) {}
