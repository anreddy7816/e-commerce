package com.foodstore.cart.api;

import com.foodstore.cart.application.WishlistService;
import com.foodstore.cart.application.WishlistService.WishlistEntry;
import com.foodstore.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wishlist")
@Tag(name = "Wishlist", description = "Saved products (signed-in customers)")
public class WishlistController {

    private final WishlistService wishlist;

    public WishlistController(WishlistService wishlist) {
        this.wishlist = wishlist;
    }

    @GetMapping
    public List<WishlistEntry> list() {
        return wishlist.list(CurrentUser.id());
    }

    @PutMapping("/items/{productId}")
    public List<WishlistEntry> add(@PathVariable UUID productId) {
        return wishlist.add(CurrentUser.id(), productId);
    }

    @DeleteMapping("/items/{productId}")
    public List<WishlistEntry> remove(@PathVariable UUID productId) {
        return wishlist.remove(CurrentUser.id(), productId);
    }
}
