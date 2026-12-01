package com.wonday.insurance.claim;

class AdminDashboardQueryException extends RuntimeException {
	AdminDashboardQueryException() { super("Dashboard days must be 7 or 14"); }
}
