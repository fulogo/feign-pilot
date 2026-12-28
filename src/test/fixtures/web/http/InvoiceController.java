package http;

import billing.BillingService;

@RestController
class InvoiceController {
    BillingService billing;

    @GetMapping("/invoices")
    int list(int customer) {
        return billing.invoices(customer);
    }
}
