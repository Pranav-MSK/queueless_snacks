package com.canteen.resource;

import com.canteen.dto.CategoryRequest;
import com.canteen.dto.FoodItemRequest;
import com.canteen.model.Category;
import com.canteen.model.FoodItem;
import com.canteen.model.Role;
import com.canteen.service.MenuService;
import com.canteen.util.SessionAuthHelper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.util.List;

/**
 * ADMIN-only menu management endpoints. Every method checks the session role first.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminMenuResource {

    private final MenuService menuService;
    private final SessionAuthHelper sessionAuthHelper;

    public AdminMenuResource(MenuService menuService, SessionAuthHelper sessionAuthHelper) {
        this.menuService = menuService;
        this.sessionAuthHelper = sessionAuthHelper;
    }

    /** Admin read: every category, so a deactivated one can be activated again. */
    @GetMapping("/categories")
    public ResponseEntity<List<Category>> listCategories(HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.listAllCategories());
    }

    /** Admin read: every food item, the deactivated ones included. */
    @GetMapping("/foods")
    public ResponseEntity<List<FoodItem>> listFoods(HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.listFoods(null, true));
    }

    @PostMapping("/categories")
    public ResponseEntity<Category> createCategory(@RequestBody CategoryRequest request,
                                                   HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        Category created = menuService.createCategory(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/categories/{categoryId}")
    public ResponseEntity<Category> updateCategory(@PathVariable int categoryId,
                                                   @RequestBody CategoryRequest request,
                                                   HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.updateCategory(categoryId, request));
    }

    @DeleteMapping("/categories/{categoryId}")
    public ResponseEntity<Category> deleteCategory(@PathVariable int categoryId,
                                                   HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.deactivateCategory(categoryId));
    }

    @PatchMapping("/categories/{categoryId}/activate")
    public ResponseEntity<Category> activateCategory(@PathVariable int categoryId,
                                                     HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.activateCategory(categoryId));
    }

    @PostMapping("/foods")
    public ResponseEntity<FoodItem> createFood(@RequestBody FoodItemRequest request,
                                               HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        FoodItem created = menuService.createFood(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/foods/{foodId}")
    public ResponseEntity<FoodItem> updateFood(@PathVariable int foodId,
                                               @RequestBody FoodItemRequest request,
                                               HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.updateFood(foodId, request));
    }

    @PatchMapping("/foods/{foodId}/availability")
    public ResponseEntity<FoodItem> setAvailability(@PathVariable int foodId,
                                                    @RequestParam Boolean available,
                                                    HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.setFoodAvailability(foodId, available));
    }

    @PatchMapping("/foods/{foodId}/deactivate")
    public ResponseEntity<FoodItem> deactivateFood(@PathVariable int foodId,
                                                   HttpServletRequest httpRequest) throws SQLException {
        requireAdmin(httpRequest);
        return ResponseEntity.ok(menuService.deactivateFood(foodId));
    }

    private void requireAdmin(HttpServletRequest httpRequest) {
        sessionAuthHelper.requireRole(httpRequest.getSession(false), Role.ADMIN);
    }
}
