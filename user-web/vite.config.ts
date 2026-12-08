import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 농업 서버를 18081로 실행한다면 FARM_API_TARGET 환경변수로 지정한다.
const farmApiTarget = process.env.FARM_API_TARGET || "http://127.0.0.1:8081"
const insuranceApiTarget = process.env.INSURANCE_API_TARGET || "http://127.0.0.1:8080"
const wonbankApiTarget = process.env.WONBANK_API_TARGET || "http://127.0.0.1:8082"

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    // Shared drives may not emit file change events reliably.
    watch: { usePolling: true, interval: 500 },
    proxy: {
      '/api/wonbank/': {
        target: wonbankApiTarget,
        rewrite: path => path.replace(/^\/api\/wonbank(?=\/)/, '/api'),
      },
      '/api/insurance/banking/': { target: insuranceApiTarget, rewrite: path => path.replace('/api/insurance/banking/', '/api/banking/') },
      '/api/insurance/member/': { target: insuranceApiTarget, rewrite: path => path.replace('/api/insurance/member/', '/api/member/') },
      '/api/farm/': {
        target: farmApiTarget,
        rewrite: (path) => path.replace(/^\/api\/farm(?=\/)/, '/api'),
      },
      '/api/insurance/admin/claims': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/admin/claims', '/api/admin/claims'),
      },
      '/api/insurance/admin/weather/': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/admin/weather/', '/api/admin/weather/'),
      },
      '/api/insurance/weather/': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/weather/', '/api/weather/'),
      },
      '/api/insurance/platform/link': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/platform/link', '/api/platform/link'),
      },
      '/api/insurance/rewards/': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/rewards/', '/api/rewards/'),
      },
      '/api/insurance/platform/salary-account': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/platform/salary-account', '/api/platform/salary-account'),
      },
      '/api/insurance/claims': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/claims', '/api/claims'),
      },
      '/api/insurance/contracts': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/contracts', '/api/contracts'),
        configure: (proxy) => {
          proxy.on('proxyRes', (response) => {
            const location = response.headers.location
            if (location) {
              response.headers.location = location.replace(
                /^\/api\/contracts(?=\/|[?#]|$)/,
                '/api/insurance/contracts',
              )
            }
          })
        },
      },
      '/api/insurance/products': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/products', '/api/products'),
      },
      '/api/insurance/consultation/': {
        target: insuranceApiTarget,
        rewrite: path => path.replace('/api/insurance/consultation/', '/api/consultation/'),
      },
      '/api/insurance/auth/': {
        target: insuranceApiTarget,
        rewrite: (path) => path.replace('/api/insurance/auth/', '/api/auth/'),
      },
    },
  },
})
