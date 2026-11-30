const time = new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", dateStyle: "medium", timeStyle: "short" });
export const contractTime = (value: string) => time.format(new Date(value)) + " (GMT+9)";
