package com.canteen.dto;

/**
 * Request payload for creating or updating a menu category.
 */
public class CategoryRequest {
    private String categoryName;
    private String description;

    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
