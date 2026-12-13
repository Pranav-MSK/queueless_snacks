package com.canteen.service;

import com.canteen.dao.CategoryDao;
import com.canteen.dao.FoodItemDao;
import com.canteen.dto.CategoryRequest;
import com.canteen.dto.FoodItemRequest;
import com.canteen.model.Category;
import com.canteen.model.FoodItem;
import com.canteen.util.ApiException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

/**
 * Business logic for public menu browsing and admin category/food management.
 */
@Service
public class MenuService {

    private final CategoryDao categoryDao;
    private final FoodItemDao foodItemDao;

    public MenuService(CategoryDao categoryDao, FoodItemDao foodItemDao) {
        this.categoryDao = categoryDao;
        this.foodItemDao = foodItemDao;
    }

    public List<Category> listCategories() throws SQLException {
        return categoryDao.findAll(false);
    }

    /** Admin list: every category, the deactivated ones included. */
    public List<Category> listAllCategories() throws SQLException {
        return categoryDao.findAll(true);
    }

    public boolean isCategoryActive(int categoryId) throws SQLException {
        return categoryDao.findById(categoryId).map(Category::isActive).orElse(false);
    }

    public List<FoodItem> listFoods(Integer categoryId, boolean includeInactive) throws SQLException {
        if (categoryId != null) {
            return foodItemDao.findByCategoryId(categoryId, includeInactive);
        }
        return foodItemDao.findAll(includeInactive);
    }

    public FoodItem getFood(int foodId) throws SQLException {
        return foodItemDao.findById(foodId)
                .orElseThrow(() -> ApiException.notFound("Food item not found"));
    }

    public Category createCategory(CategoryRequest req) throws SQLException {
        String name = validateCategoryName(req);
        if (categoryDao.existsByName(name)) {
            throw ApiException.conflict("Category name already exists");
        }
        Category category = new Category();
        category.setCategoryName(name);
        category.setDescription(trimOrNull(req.getDescription()));
        category.setActive(true);
        return categoryDao.create(category);
    }

    public Category updateCategory(int categoryId, CategoryRequest req) throws SQLException {
        Category existing = categoryDao.findById(categoryId)
                .orElseThrow(() -> ApiException.notFound("Category not found"));
        String name = validateCategoryName(req);
        if (!existing.getCategoryName().equalsIgnoreCase(name) && categoryDao.existsByName(name)) {
            throw ApiException.conflict("Category name already exists");
        }
        existing.setCategoryName(name);
        existing.setDescription(trimOrNull(req.getDescription()));
        categoryDao.update(existing);
        return existing;
    }

    public Category deactivateCategory(int categoryId) throws SQLException {
        Category existing = categoryDao.findById(categoryId)
                .orElseThrow(() -> ApiException.notFound("Category not found"));
        if (existing.isActive()) {
            categoryDao.setActive(categoryId, false);
        }
        existing.setActive(false);
        return existing;
    }

    public Category activateCategory(int categoryId) throws SQLException {
        Category existing = categoryDao.findById(categoryId)
                .orElseThrow(() -> ApiException.notFound("Category not found"));
        if (!existing.isActive()) {
            categoryDao.setActive(categoryId, true);
        }
        existing.setActive(true);
        return existing;
    }

    public FoodItem createFood(FoodItemRequest req) throws SQLException {
        validateFoodRequest(req);
        requireActiveCategory(req.getCategoryId());

        FoodItem item = new FoodItem();
        item.setCategoryId(req.getCategoryId());
        item.setFoodName(req.getFoodName().trim());
        item.setDescription(trimOrNull(req.getDescription()));
        item.setPrice(req.getPrice());
        item.setAvailability(req.getAvailability() != null ? req.getAvailability() : true);
        item.setActive(true);
        item.setImagePath(trimOrNull(req.getImagePath()));
        return foodItemDao.create(item);
    }

    public FoodItem updateFood(int foodId, FoodItemRequest req) throws SQLException {
        FoodItem existing = foodItemDao.findById(foodId)
                .orElseThrow(() -> ApiException.notFound("Food item not found"));
        validateFoodRequest(req);
        requireActiveCategory(req.getCategoryId());

        existing.setCategoryId(req.getCategoryId());
        existing.setFoodName(req.getFoodName().trim());
        existing.setDescription(trimOrNull(req.getDescription()));
        existing.setPrice(req.getPrice());
        if (req.getAvailability() != null) {
            existing.setAvailability(req.getAvailability());
        }
        existing.setImagePath(trimOrNull(req.getImagePath()));
        foodItemDao.update(existing);
        return getFood(foodId);
    }

    public FoodItem setFoodAvailability(int foodId, Boolean availability) throws SQLException {
        if (availability == null) {
            throw ApiException.badRequest("availability boolean is required");
        }
        FoodItem existing = getFood(foodId);
        if (!existing.isActive()) {
            throw ApiException.badRequest("Cannot change availability of a deactivated food item");
        }
        foodItemDao.updateAvailability(foodId, availability);
        return getFood(foodId);
    }

    public FoodItem deactivateFood(int foodId) throws SQLException {
        getFood(foodId);
        foodItemDao.deactivate(foodId);
        return getFood(foodId);
    }

    private void requireActiveCategory(int categoryId) throws SQLException {
        Category category = categoryDao.findById(categoryId)
                .orElseThrow(() -> ApiException.notFound("Category not found"));
        if (!category.isActive()) {
            throw ApiException.conflict("Category is deactivated");
        }
    }

    private String validateCategoryName(CategoryRequest req) {
        if (req == null || req.getCategoryName() == null || req.getCategoryName().trim().isEmpty()) {
            throw ApiException.badRequest("Category name is required");
        }
        return req.getCategoryName().trim();
    }

    private void validateFoodRequest(FoodItemRequest req) {
        if (req == null) {
            throw ApiException.badRequest("Food item payload is required");
        }
        if (req.getCategoryId() == null || req.getCategoryId() <= 0) {
            throw ApiException.badRequest("Valid categoryId is required");
        }
        if (req.getFoodName() == null || req.getFoodName().trim().isEmpty()) {
            throw ApiException.badRequest("Food name is required");
        }
        if (req.getPrice() == null || req.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw ApiException.badRequest("Price must be greater than 0");
        }
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
