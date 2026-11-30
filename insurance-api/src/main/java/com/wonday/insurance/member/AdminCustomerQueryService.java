package com.wonday.insurance.member;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.platform.FarmPlatformProperties;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
class AdminCustomerQueryService {
	private final MemberAccessService access;
	private final AdminCustomerRepository customers;
	private final FarmPlatformProperties farm;
	private final Clock clock;

	AdminCustomerView.Page<AdminCustomerView.Customer> list(long adminId, String name, Long memberId, Long beforeId, int limit) {
		access.requireAdmin(adminId); validatePage(beforeId,limit);
		String search=name==null?null:name.strip();
		if (search!=null && (search.length()>100 || search.codePoints().anyMatch(Character::isISOControl)) || memberId!=null && memberId<=0)
			throw AdminCustomerQueryException.invalidQuery();
		if (search!=null && search.isEmpty()) search=null;
		// LOCATE로 부분 일치 검색해 %, _도 검색 문자열 그대로 취급한다.
		return page(customers.list(search,memberId,beforeId,PageRequest.of(0,limit+1)),limit,this::customer,AdminCustomerRepository.CustomerRow::getId);
	}
	AdminCustomerView.Detail detail(long adminId, String rawId) {
		access.requireAdmin(adminId); long id=id(rawId);
		var profile=customers.customer(id).orElseThrow(AdminCustomerQueryException::notFound);
		var link=customers.link(id).orElse(null);
		boolean linked=link!=null && link.getWorkerId()!=null && link.getWorkerId()>0 && link.getConsentVersion()!=null && !link.getConsentVersion().isBlank();
		var state=new AdminCustomerView.Link(linked,!linked || !farm.consentVersion().equals(link.getConsentVersion()),
			linked?link.getConsentVersion():null,linked?ApiTime.fromUtc(link.getConsentedAt()):null);
		return new AdminCustomerView.Detail(customer(profile),state);
	}
	AdminCustomerView.Page<AdminCustomerView.Contract> contracts(long adminId, String rawId, Long beforeId, int limit) {
		access.requireAdmin(adminId); validatePage(beforeId,limit); long id=id(rawId);
		customers.customer(id).orElseThrow(AdminCustomerQueryException::notFound);
		LocalDateTime now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
		return page(customers.contracts(id,beforeId,PageRequest.of(0,limit+1)),limit,row -> {
			// 저장 상태를 고치지 않고 현재 시각에 따른 보장 시작 예정·만료 상태만 응답에서 계산한다.
			String status=row.getStatus();
			if (status.equals("ACTIVE")) {
				if (!row.getCoverageTo().isAfter(now)) status="EXPIRED";
				else if (row.getCoverageFrom().isAfter(now)) status="PENDING";
			}
			return new AdminCustomerView.Contract(row.getId(),row.getMemberId(),row.getProductVersionId(),row.getProductName(),row.getProductVersionNo(),status,
				ApiTime.fromUtc(row.getAcceptedAt()),ApiTime.fromUtc(row.getCoverageFrom()),ApiTime.fromUtc(row.getCoverageTo()));
		},AdminCustomerRepository.ContractRow::getId);
	}
	private AdminCustomerView.Customer customer(AdminCustomerRepository.CustomerRow row) {
		String digits=row.getPhone()==null?"":row.getPhone().replaceAll("[^0-9]","");
		String masked=digits.length()<4?null:"***-****-"+digits.substring(digits.length()-4);
		return new AdminCustomerView.Customer(row.getId(),row.getName(),row.getNationalityType(),masked);
	}
	private static long id(String raw) {
		try { if(raw!=null && raw.matches("[1-9][0-9]*")) return Long.parseLong(raw); } catch(NumberFormatException ignored) {}
		throw new AdminCustomerQueryException(HttpStatus.BAD_REQUEST,"INVALID_CUSTOMER_ID","Invalid customer ID");
	}
	private static void validatePage(Long beforeId,int limit) { if(beforeId!=null && beforeId<=0 || limit<1 || limit>100) throw AdminCustomerQueryException.invalidQuery(); }
	private static <T,V> AdminCustomerView.Page<V> page(List<T> rows,int limit,Function<T,V> convert,Function<T,Long> id) {
		boolean more=rows.size()>limit; var visible=rows.subList(0,Math.min(rows.size(),limit));
		return new AdminCustomerView.Page<>(visible.stream().map(convert).toList(),more,more?id.apply(visible.getLast()):null);
	}
}
