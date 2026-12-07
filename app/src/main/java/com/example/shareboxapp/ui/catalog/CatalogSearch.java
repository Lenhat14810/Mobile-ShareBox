package com.example.shareboxapp.ui.catalog;

import java.util.List;
import java.util.stream.Collectors;
import static com.example.shareboxapp.data.Models.*;

final class CatalogSearch {
    private CatalogSearch() {}

    static List<Product> available(State state,String query){
        String needle=search(query);
        return state.products.stream().filter(p->p.status==Status.ACTIVE &&
            search(p.name+" "+p.category+" "+p.location+" "+p.description).contains(needle)).collect(Collectors.toList());
    }
}
