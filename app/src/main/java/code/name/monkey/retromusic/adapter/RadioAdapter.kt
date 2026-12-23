package code.name.monkey.retromusic.adapter

import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.setPadding
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import android.widget.TextView
import code.name.monkey.retromusic.extensions.accentColor
import code.name.monkey.retromusic.util.RadioFavorites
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
    private val onSourcesClick: (RadioStation) -> Unit = {},
    private val onFavoriteClick: (RadioStation) -> Unit = {}
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    /** A row of the list: a section title, or a station. */
    private sealed class Row {
        data class Header(val titleRes: Int) : Row()
        data class Item(val station: RadioStation, val favorite: Boolean) : Row()
    }

    private var rows: List<Row> = buildRows(dataSet)

    /** Favourites (if there are any) get a title, and so does the rest under them. */
    private fun buildRows(stations: List<RadioStation>): List<Row> {
        val items = stations.map { Row.Item(it, RadioFavorites.isFavorite(it)) }
        if (items.none { it.favorite }) return items
        return listOf<Row>(Row.Header(R.string.radio_favorites)) +
                items.filter { it.favorite } +
                (if (items.any { !it.favorite }) listOf(Row.Header(R.string.radio_all_stations)) else emptyList()) +
                items.filter { !it.favorite }
    }

    override fun getItemViewType(position: Int): Int = if (rows[position] is Row.Header) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(activity)
        return if (viewType == 0) {
            HeaderHolder(inflater.inflate(R.layout.item_radio_header, parent, false) as TextView)
        } else {
            ViewHolder(ItemListBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderHolder).title.apply {
                setText(row.titleRes)
                setTextColor(activity.accentColor())
            }
            is Row.Item -> bindStation(holder as ViewHolder, row)
        }
    }

    private fun bindStation(holder: ViewHolder, row: Row.Item) {
        val station = row.station
        val binding = holder.binding
        binding.title.text = station.name
        binding.text.text = station.frequency ?: activity.getString(R.string.radio)
        // The heart: tap to add the station to the favourites, or take it out.
        binding.menu.setImageResource(if (row.favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        binding.menu.setColorFilter(
            if (row.favorite) activity.accentColor()
            else ATHUtil.resolveColor(activity, androidx.appcompat.R.attr.colorControlNormal),
            PorterDuff.Mode.SRC_IN
        )
        binding.menu.contentDescription = activity.getString(
            if (row.favorite) R.string.radio_favorite_remove else R.string.radio_favorite_add
        )
        binding.menu.setOnClickListener { onFavoriteClick(station) }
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

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        if (holder is ViewHolder) Glide.with(activity).clear(holder.binding.logo)
    }

    override fun getItemCount(): Int = rows.size

    /** Shows [list], animating stations that moved (for example a new favourite going up). */
    fun swapDataSet(list: List<RadioStation>) {
        val newRows = buildRows(list)
        val oldRows = rows
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = oldRows.size
            override fun getNewListSize() = newRows.size
            override fun areItemsTheSame(o: Int, n: Int): Boolean {
                val a = oldRows[o]
                val b = newRows[n]
                return when {
                    a is Row.Header && b is Row.Header -> a.titleRes == b.titleRes
                    a is Row.Item && b is Row.Item -> a.station.name == b.station.name
                    else -> false
                }
            }

            override fun areContentsTheSame(o: Int, n: Int) = oldRows[o] == newRows[n]
        })
        dataSet = list
        rows = newRows
        diff.dispatchUpdatesTo(this)
    }

    private class HeaderHolder(val title: TextView) : RecyclerView.ViewHolder(title)

    inner class ViewHolder(val binding: ItemListBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            itemView.setOnClickListener {
                val position = bindingAdapterPosition
                (rows.getOrNull(position) as? Row.Item)?.let { onStationClick(it.station) }
            }
            // Press and hold: choose between the sources of a station (Noor Dubai).
            itemView.setOnLongClickListener {
                val station = (rows.getOrNull(bindingAdapterPosition) as? Row.Item)?.station
                if (station != null && station.hasSources) {
                    onSourcesClick(station)
                    true
                } else false
            }
        }
    }
}

/** `image` is a ShapeableImageView on phones and an AppCompatImageView on tablets, so the binding exposes it as a View. */
private val ItemListBinding.logo: ImageView
    get() = image as ImageView
