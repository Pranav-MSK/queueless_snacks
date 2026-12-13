package com.canteen.resource;

import com.canteen.model.Category;
import com.canteen.model.FoodItem;
import com.canteen.service.MenuService;
import com.canteen.util.ApiException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.util.List;

/**
 * Public read-only menu endpoints. No authentication is required.
 */
@RestController
@RequestMapping("/api")
public class MenuResource {

    private final MenuService menuService;

    public MenuResource(MenuService menuService) {
        this.menuService = menuService;
    }

    @GetMapping("/categories")
    public ResponseEntity<List<Category>> listCategories() throws SQLException {
        return ResponseEntity.ok(menuService.listCategories());
    }

    @GetMapping("/foods")
    public ResponseEntity<List<FoodItem>> listFoods(@RequestParam(required = false) Integer categoryId)
            throws SQLException {
        return ResponseEntity.ok(menuService.listFoods(categoryId, false));
    }

    @GetMapping("/foods/{foodId}")
    public ResponseEntity<FoodItem> getFood(@PathVariable int foodId) throws SQLException {
        FoodItem item = menuService.getFood(foodId);
        if (!item.isActive() || !menuService.isCategoryActive(item.getCategoryId())) {
            throw ApiException.notFound("Food item not found");
        }
        return ResponseEntity.ok(item);
    }
}
