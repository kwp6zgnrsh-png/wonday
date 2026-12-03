export type ProductJson = null | boolean | number | string | ProductJson[] | { [key: string]: ProductJson };
export type InsuranceProduct = Readonly<{
  id: number;
  productCode: string;
  name: string;
  description: string | null;
  productVersionId: number;
  versionNo: number;
  salesStartAt: string;
  salesEndAt: string | null;
  premiumTerms: ProductJson;
  coveragePeriod: "P1Y";
}>;
export type InsuranceProductDetail = Readonly<{
  product: InsuranceProduct;
  termsText: string;
  eligibleWorkGroups: ProductJson;
  stationSelectionRule: ProductJson;
  windowRule: ProductJson;
  indexRules: ProductJson;
  payoutRules: ProductJson;
}>;

export class InsuranceProductError extends Error {
  readonly status: number | null;
  constructor(message: string, status: number | null = null) {
    super(message);
    this.name = "InsuranceProductError";
    this.status = status;
  }
}
const invalidResponse = () => new InsuranceProductError("상품 정보를 확인할 수 없어요. 다시 시도해 주세요.");
const object = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === "object" && !Array.isArray(value);
const positiveId = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) > 0;
const text = (value: unknown): value is string => typeof value === "string" && value.trim().length > 0;
const instant = (value: unknown): value is string => typeof value === "string" &&
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) && Number.isFinite(Date.parse(value));

function summary(value: unknown): InsuranceProduct {
  if (!object(value) || !positiveId(value.id) || !positiveId(value.productVersionId) || !positiveId(value.versionNo) ||
      !text(value.productCode) || !text(value.name) || (value.description !== null && typeof value.description !== "string") ||
      !instant(value.salesStartAt) || (value.salesEndAt !== null && !instant(value.salesEndAt)) ||
      !Object.hasOwn(value, "premiumTerms") || value.coveragePeriod !== "P1Y") throw invalidResponse();
  return {
    id: value.id, productCode: value.productCode, name: value.name, description: value.description as string | null,
    productVersionId: value.productVersionId, versionNo: value.versionNo,
    salesStartAt: value.salesStartAt, salesEndAt: value.salesEndAt as string | null, premiumTerms: value.premiumTerms as ProductJson,
    coveragePeriod: value.coveragePeriod,
  };
}

// 공개 GET API다. 세션을 강제하거나 상품 규칙의 미정 JSON 구조를 화면에서 추정하지 않는다.
// 본문 읽기까지 시간 제한을 유지하고, 화면을 떠나면 진행 중인 조회를 중단한다.
async function request<T>(path: string, parse: (value: unknown) => T, signal?: AbortSignal): Promise<T> {
  const controller = new AbortController();
  const abort = () => controller.abort();
  if (signal?.aborted) controller.abort();
  else signal?.addEventListener("abort", abort, { once: true });
  const timer = globalThis.setTimeout(abort, 15_000);
  try {
    const response = await fetch("/api/insurance/products" + path, {
      method: "GET", credentials: "same-origin", cache: "no-store", redirect: "error",
      headers: { Accept: "application/json" }, signal: controller.signal,
    });
    if (response.status === 404) throw new InsuranceProductError("현재 판매 중인 상품이 아니거나 상품 정보를 찾을 수 없어요. 목록에서 다시 확인해 주세요.", 404);
    if (response.status !== 200) throw new InsuranceProductError("상품을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.", response.status);
    if (!response.headers.get("Content-Type")?.toLowerCase().includes("application/json")) throw invalidResponse();
    const value: unknown = await response.json();
    if (controller.signal.aborted) throw new DOMException("Aborted", "AbortError");
    return parse(value);
  } catch (error) {
    if (signal?.aborted || error instanceof InsuranceProductError) throw error;
    throw new InsuranceProductError("상품 정보를 불러오지 못했어요. 연결 상태를 확인하고 다시 시도해 주세요.");
  } finally {
    globalThis.clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }
}

export function getInsuranceProducts(signal?: AbortSignal): Promise<InsuranceProduct[]> {
  return request("", value => {
    if (!Array.isArray(value)) throw invalidResponse();
    const products = value.map(summary);
    if (new Set(products.map(product => product.id)).size !== products.length) throw invalidResponse();
    return products;
  }, signal);
}

export function getInsuranceProduct(productId: number, signal?: AbortSignal): Promise<InsuranceProductDetail> {
  if (!positiveId(productId)) return Promise.reject(invalidResponse());
  return request(`/${productId}`, value => {
    if (!object(value) || typeof value.termsText !== "string") throw invalidResponse();
    const product = summary(value.product);
    if (product.id !== productId) throw invalidResponse();
    const fields = ["eligibleWorkGroups", "stationSelectionRule", "windowRule", "indexRules", "payoutRules"] as const;
    if (fields.some(field => !Object.hasOwn(value, field))) throw invalidResponse();
    if (!object(value.windowRule) || value.windowRule.coveragePeriod !== product.coveragePeriod) throw invalidResponse();
    return { product, termsText: value.termsText,
      eligibleWorkGroups: value.eligibleWorkGroups as ProductJson, stationSelectionRule: value.stationSelectionRule as ProductJson,
      windowRule: value.windowRule as ProductJson, indexRules: value.indexRules as ProductJson, payoutRules: value.payoutRules as ProductJson };
  }, signal);
}
