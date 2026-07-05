package org.example;

import org.example.annotations.Autowired;
import org.example.annotations.Component;
import org.example.container.AnnotationContainer;

@Component
class OrderService {
    public OrderService() {}

    public void placeOrder() {
        System.out.println("Order placed");
    }
}

@Component
class ShoppingCart {
    public ShoppingCart() {}

    public void addItem() {
        System.out.println("Item added to cart");
    }
}

@Component
class CheckoutService {
    public CheckoutService() {}

    @Autowired
    private OrderService orderService;
    @Autowired
    private ShoppingCart cart;

    public OrderService getOrderService() {
        return orderService;
    }

    public ShoppingCart getCart() {
        return cart;
    }

    public void checkout() {
        orderService.placeOrder();
        cart.addItem();
        System.out.println("Checkout complete");
    }
}

public class Main {
    public static void main(String[] args) {
        AnnotationContainer container = new AnnotationContainer();
        container.scan("org.example");

        CheckoutService checkout = container.getBean(CheckoutService.class);
        checkout.checkout();

        System.out.println("OrderService injected? " + (checkout.getOrderService() != null));
        System.out.println("ShoppingCart injected? " + (checkout.getCart() != null));

        container.close();
    }
}