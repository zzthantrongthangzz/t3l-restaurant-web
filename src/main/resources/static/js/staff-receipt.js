const receipt = document.querySelector('.receipt');
const printButton = document.querySelector('[data-receipt-print]');
const printError = document.querySelector('[data-receipt-error]');
const qr = receipt.querySelector('[data-receipt-qr]');
const pageSize = document.head.appendChild(document.createElement('style'));

const fitPaper = () => {
  const height = Math.ceil(receipt.getBoundingClientRect().height * 25.4 / 96) + 1;
  pageSize.textContent = `@page { size: 80mm ${height}mm; margin: 0; }`;
};

async function printReceipt() {
  printButton.disabled = true;
  printError.hidden = true;
  try {
    const imageReady = !qr || await qr.decode().then(() => true, () => false);
    const response = await fetch(receipt.dataset.statusUrl, { cache: 'no-store', headers: { Accept: 'application/json' } });
    if (!response.ok || response.redirected) throw new Error();
    const status = await response.json();
    if (status.status !== receipt.dataset.paymentState || status.paymentCode !== (receipt.dataset.paymentCode ?? '')
        || status.invoiceVersion !== receipt.dataset.invoiceVersion) {
      location.reload();
      return;
    }
    if (!imageReady) {
      printError.textContent = 'Không tải được mã QR. Hãy tải lại bản xem trước trước khi in.';
      printError.hidden = false;
      return;
    }
    fitPaper();
    window.print();
  } catch {
    printError.textContent = 'Chưa kiểm tra được trạng thái hóa đơn. Hãy thử in lại.';
    printError.hidden = false;
  } finally {
    printButton.disabled = false;
  }
}

fitPaper();
window.addEventListener('beforeprint', fitPaper);
printButton.addEventListener('click', printReceipt);
if (receipt.dataset.autoPrint === 'true') printReceipt();
