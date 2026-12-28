package shop;

@RestController
class ShopController {
    @GetMapping("/items")
    int items() { return 1; }
}
