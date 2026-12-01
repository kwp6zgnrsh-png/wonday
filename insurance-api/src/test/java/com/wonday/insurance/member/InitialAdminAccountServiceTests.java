package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

class InitialAdminAccountServiceTests {

	@Test void noCredentialsDisablesInitializationWithoutReadingOrWritingAccounts() {
		var members = mock(MemberRepository.class); var passwords = mock(PasswordEncoder.class); var ids = mock(MemberLoginIdPolicy.class);
		var service = new InitialAdminAccountService(members, passwords, ids);
		service.initialize(new InitialAdminProperties(null, null, null));
		service.initialize(new InitialAdminProperties("", "", "관리자"));
		verifyNoInteractions(members, passwords, ids);
	}

	@Test void partialOrInvalidConfigurationIsRejectedBeforeDatabaseAccessWithoutLeakingSecrets() {
		var members = mock(MemberRepository.class); var passwords = mock(PasswordEncoder.class); var ids = mock(MemberLoginIdPolicy.class);
		var service = new InitialAdminAccountService(members, passwords, ids);
		for (var properties : invalidSettings()) {
			assertThatThrownBy(() -> service.initialize(properties)).isInstanceOf(IllegalStateException.class)
				.hasMessageStartingWith("Initial administrator configuration is invalid")
				.hasMessageNotContaining("Secret-test-password");
		}
		verifyNoInteractions(members, passwords, ids);
	}

	@Test void startupRunsTheTransactionalInitializerAndDoesNotSwallowFailures() {
		var accounts = mock(InitialAdminAccountService.class);
		var properties = new InitialAdminProperties("operator", "Secret-test-password", "관리자");
		var startup = new InitialAdminStartup(accounts, properties);
		startup.run(new DefaultApplicationArguments()); verify(accounts).initialize(properties);
		doThrow(new IllegalStateException("Initial administrator login ID belongs to a non-administrator")).when(accounts).initialize(properties);
		assertThatThrownBy(() -> startup.run(new DefaultApplicationArguments())).isInstanceOf(IllegalStateException.class);
	}

	@Test void propertyDiagnosticsAlwaysRedactCredentials() {
		assertThat(new InitialAdminProperties("private-operator", "Secret-test-password", "관리자").toString()).isEqualTo("InitialAdminProperties[redacted]");
	}

	static List<InitialAdminProperties> invalidSettings() {
		String password = "Secret-test-password";
		return List.of(new InitialAdminProperties("operator", "", "관리자"), new InitialAdminProperties("", password, "관리자"),
			new InitialAdminProperties("operator", "short", "관리자"), new InitialAdminProperties("operator", "가".repeat(25), "관리자"),
			new InitialAdminProperties("o".repeat(101), password, "관리자"), new InitialAdminProperties("operator\n", password, "관리자"),
			new InitialAdminProperties("operator", password, " "), new InitialAdminProperties("operator", password, "x".repeat(101)),
			new InitialAdminProperties("operator", password, "관리자\n"), new InitialAdminProperties("operator", "password\nwith-control", "관리자"),
			new InitialAdminProperties(" ", " ", "관리자"));
	}
}
