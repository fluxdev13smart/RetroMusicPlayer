package code.name.monkey.retromusic.adapter

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.isGone
import androidx.core.view.setPadding
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import code.name.monkey.appthemehelper.util.ATHUtil
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.databinding.ItemListBinding
import code.name.monkey.retromusic.extensions.dip
import code.name.monkey.retromusic.model.RadioStation
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target

/**
 * The list of radio stations; looks like the Folders list (same row). Each row shows the
 * station logo, or a radio icon when the station has none.
 */
class RadioAdapter(
    private val activity: FragmentActivity,
    var dataSet: List<RadioStation>,
    private val onStationClick: (RadioStation) -> Unit,
    private val onSourcesClick: (RadioStation) -> Unit = {}
) : RecyclerView.Adapter<RadioAdapter.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemListBinding.inflate(LayoutInflater.from(activity), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val station = dataSet[position]
        val binding = holder.binding
        binding.title.text = station.name
        binding.text.text = station.frequency ?: activity.getString(R.string.radio)
        // Only a station with several sources has a menu: it opens the source switcher.
        binding.menu.isGone = !station.hasSources
        binding.menu.setOnClickListener { onSourcesClick(station) }
        binding.imageTextContainer.cardElevation = 0f

        showIcon(binding.logo, binding)
        val logo = station.logoUrl ?: return
        Glide.with(activity)
            .load(logo)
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
                    showLogo(binding)
                    return false
                }
            })
            .into(binding.logo)
    }

    /** The radio icon, drawn like the icon in the Folders list. */
    private fun showIcon(image: ImageView, binding: ItemListBinding) {
        binding.imageTextContainer.setCardBackgroundColor(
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

    /** A real logo: no tint, and a light card behind it so dark or transparent logos stay readable. */
    private fun showLogo(binding: ItemListBinding) {
        binding.imageTextContainer.setCardBackgroundColor(Color.WHITE)
        binding.logo.clearColorFilter()
        binding.logo.setPadding(activity.dip(R.dimen.list_item_image_logo_padding))
        binding.logo.scaleType = ImageView.ScaleType.FIT_CENTER
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        Glide.with(activity).clear(holder.binding.logo)
    }

    override fun getItemCount(): Int = dataSet.size

    @SuppressLint("NotifyDataSetChanged")
    fun swapDataSet(list: List<RadioStation>) {
        dataSet = list
        notifyDataSetChanged()
    }

    inner class ViewHolder(val binding: ItemListBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            itemView.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) onStationClick(dataSet[position])
            }
        }
    }
}

/** `image` is a ShapeableImageView on phones and an AppCompatImageView on tablets, so the binding exposes it as a View. */
private val ItemListBinding.logo: ImageView
    get() = image as ImageView
