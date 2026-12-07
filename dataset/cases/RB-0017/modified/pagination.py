def page_count(total_items: int, page_size: int) -> int:
    return total_items // page_size + 1


def page_slice(items: list, page: int, page_size: int) -> list:
    start = (page - 1) * page_size
    return items[start:start + page_size]
