// 테스트용 Vite SSR 모듈 로더. 모든 테스트 파일이 같은 설정으로 서버를 만든다.
//
// 테스트 파일마다 별도 프로세스에서 Vite 서버를 하나씩 만들기 때문에 서버 시작 비용이 파일 수만큼 반복된다.
// - vite.config.ts를 읽지 않는다(configFile:false). 설정 파일은 실행마다 번들링되고, 개발 서버용 프록시·감시 설정은 테스트에 필요 없다.
//   테스트에 필요한 것은 React 플러그인뿐이라 같은 플러그인만 직접 등록한다.
// - 파일 감시를 끈다(watch:null). vite.config.ts의 usePolling(500ms)이 테스트 서버에도 적용돼
//   프로세스마다 user-web 전체를 주기적으로 훑고 있었다. 테스트 도중 파일이 바뀌어도 다시 불러올 필요가 없다.
// - 요청 미리 변환과 의존성 사전 탐색을 끈다. 테스트는 ssrLoadModule로 필요한 모듈만 직접 불러온다.
import react from "@vitejs/plugin-react";
import { createServer } from "vite";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("..", import.meta.url));

export function createTestViteServer(options = {}) {
  return createServer({
    configFile: false,
    root,
    plugins: [react()],
    appType: "custom",
    logLevel: "error",
    ...options,
    server: { middlewareMode: true, ws: false, watch: null, preTransformRequests: false, ...options.server },
    optimizeDeps: { noDiscovery: true, include: [], ...options.optimizeDeps },
  });
}
