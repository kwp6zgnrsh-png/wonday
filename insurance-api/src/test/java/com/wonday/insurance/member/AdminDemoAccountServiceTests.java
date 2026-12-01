package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AdminDemoAccountServiceTests {
	@Test void onlyReservedDisabledPasswordAdminCanBeUsed() {
		var members = mock(MemberRepository.class); var service = new AdminDemoAccountService(members);
		var account = AdminDemoSessionTests.member(50, AdminDemoAccountService.DISABLED_PASSWORD, MemberRole.DEMO_ADMIN);
		when(members.findByLoginId(AdminDemoAccountService.LOGIN_ID)).thenReturn(Optional.of(account));
		assertThat(service.principal().memberId()).isEqualTo(50);
		verify(members).ensureDemoAdmin(AdminDemoAccountService.LOGIN_ID, AdminDemoAccountService.DISABLED_PASSWORD);
	}
	@Test void collisionsNeverPromoteWorkersOrReuseNormalAdminCredentials() {
		for (MemberRole role : MemberRole.values()) {
			var members = mock(MemberRepository.class);
			when(members.findByLoginId(AdminDemoAccountService.LOGIN_ID)).thenReturn(Optional.of(AdminDemoSessionTests.member(7, "normal-password", role)));
			assertThatThrownBy(() -> new AdminDemoAccountService(members).principal()).isInstanceOf(IllegalStateException.class);
			verify(members, never()).save(any());
		}
	}
	@Test void allowedOriginsMustBeExactHttpOrigins() {
		assertThat(new AdminDemoProperties(true, java.util.List.of("https://wonday-admin.kwp6zgnrsh.com")).allows("https://wonday-admin.kwp6zgnrsh.com")).isTrue();
		assertThat(new AdminDemoProperties(true, java.util.List.of("http://localhost:5174")).allows("http://localhost:5174.evil")).isFalse();
		assertThatThrownBy(() -> new AdminDemoProperties(true, java.util.List.of("https://admin.example/path"))).isInstanceOf(IllegalArgumentException.class);
	}
}
