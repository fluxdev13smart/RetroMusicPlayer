package code.name.monkey.retromusic.adapter

import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.core.view.setPadding
import androidx.fragment.app.FragmentActivity
import code.name.monkey.appthemehelper.util.ATHUtil
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.dip
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.google.android.material.card.MaterialCardView

/** The station logo (or the radio icon) in a list row, the same wherever stations are listed. */
object RadioRowUi {

    fun bindLogo(
        activity: FragmentActivity,
        image: ImageView,
        card: MaterialCardView?,
        logoUrl: String?
    ) {
        showIcon(activity, image, card)
        if (logoUrl.isNullOrBlank()) return
        Glide.with(activity)
            .load(logoUrl)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean = false // keep the radio icon

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    showLogo(activity, image, card)
                    return false
                }
            })
            .into(image)
    }

    private fun showIcon(activity: FragmentActivity, image: ImageView, card: MaterialCardView?) {
        card?.setCardBackgroundColor(
            ATHUtil.resolveColor(activity, com.google.android.material.R.attr.colorSurface)
        )
        image.setPadding(activity.dip(R.dimen.list_item_image_icon_padding))
        image.scaleType = ImageView.ScaleType.CENTER_INSIDE
        image.setColorFilter(
            ATHUtil.resolveColor(activity, androidx.appcompat.R.attr.colorControlNormal),
            PorterDuff.Mode.SRC_IN
        )
        image.setImageResource(R.drawable.ic_radio)
    }

    private fun showLogo(activity: FragmentActivity, image: ImageView, card: MaterialCardView?) {
        card?.setCardBackgroundColor(Color.WHITE)
        image.clearColorFilter()
        image.setPadding(activity.dip(R.dimen.list_item_image_logo_padding))
        image.scaleType = ImageView.ScaleType.FIT_CENTER
    }
}
