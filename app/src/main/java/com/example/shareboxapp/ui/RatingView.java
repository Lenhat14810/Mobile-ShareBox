package com.example.shareboxapp.ui;

import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.content.res.AppCompatResources;
import com.example.shareboxapp.R;
import com.example.shareboxapp.data.Models.UserRating;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.OptionalDouble;

public final class RatingView {
    private RatingView(){}

    public static View create(Page page,OptionalDouble rating){
        String label=rating.isPresent()?page.getString(R.string.sb_product_rating,format(rating.getAsDouble()))
                :page.getString(R.string.sb_product_rating_unavailable);
        return render(page,rating.orElse(0),label,label,false);
    }

    public static View profile(Page page,UserRating rating){
        if(rating==null){
            String label=page.getString(R.string.sb_product_rating_unavailable);
            return render(page,0,label,label,true);
        }
        String average=format(rating.average);
        String count=page.getResources().getQuantityString(R.plurals.sb_profile_rating_count,rating.count,rating.count);
        String label=page.getString(R.string.sb_profile_rating,average,count);
        String description=page.getString(R.string.sb_profile_rating_description,average,count);
        return render(page,rating.average,label,description,true);
    }

    private static View render(Page page,double rating,String label,String description,boolean onGradient){
        LinearLayout score=page.row();
        int starSize=page.dp(20);
        for(int i=0;i<5;i++){
            Drawable filled=AppCompatResources.getDrawable(page.requireContext(),R.drawable.sb_ic_star_fill);
            Drawable outline=AppCompatResources.getDrawable(page.requireContext(),R.drawable.sb_ic_star_outline);
            if(onGradient){
                int tint=page.color(R.color.sb_rating_on_gradient);
                filled=filled.mutate();
                outline=outline.mutate();
                filled.setTint(tint);
                outline.setTint(tint);
            }
            ClipDrawable fill=new ClipDrawable(filled,Gravity.START,ClipDrawable.HORIZONTAL);
            ImageView star=new ImageView(page.requireContext());
            star.setImageDrawable(new LayerDrawable(new Drawable[]{fill,outline}));
            star.setImageLevel((int)Math.round(Math.max(0,Math.min(1,rating-i))*10000));
            star.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            score.addView(star,new LinearLayout.LayoutParams(starSize,starSize));
        }

        TextView value=page.meta(label);
        if(onGradient)value.setTextColor(page.color(R.color.white));
        value.setPaddingRelative(page.dp(7),0,0,0);
        value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.weight(score,value);
        score.setContentDescription(description);
        score.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        return score;
    }

    private static String format(double rating){
        NumberFormat format=NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        format.setMinimumFractionDigits(1);
        format.setMaximumFractionDigits(2);
        return format.format(rating);
    }
}
