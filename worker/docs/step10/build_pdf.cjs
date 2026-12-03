// Requires Playwright and Chromium, or EDGE_EXECUTABLE pointing to an installed Edge.
const path = require('node:path');
const {pathToFileURL} = require('node:url');
const {chromium} = require('playwright');
(async () => {
  const browser = await chromium.launch({headless:true,...(process.env.EDGE_EXECUTABLE ? {executablePath:process.env.EDGE_EXECUTABLE} : {})});
  try {
    const page = await browser.newPage();
    await page.goto(pathToFileURL(path.join(__dirname,'MAINTENANCE_GUIDE.html')).href);
    await page.evaluate(() => document.fonts.ready);
    await page.pdf({path:path.join(__dirname,'MAINTENANCE_GUIDE.pdf'),format:'Letter',printBackground:true,preferCSSPageSize:true,
      displayHeaderFooter:true,headerTemplate:'<div></div>',footerTemplate:'<div style="width:100%;font-family:Arial,sans-serif;font-size:9px;color:#666;text-align:center;">WONDAY 유지보수 가이드 / <span class="pageNumber"></span></div>',
      margin:{top:'1in',bottom:'1in',left:'1in',right:'1in'}});
    console.log('PDF generated');
  } finally { await browser.close(); }
})().catch(error => {console.error(error);process.exitCode=1;});
