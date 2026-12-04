package com.example.mystickerkeyboard

import android.content.Context
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.load
import java.io.File

class StickerAdapter(
    private var stickerFiles: List<File>,
    private val onStickerClick: (File) -> Unit,
    private val onStickerLongClick: ((File) -> Unit)? = null
) : RecyclerView.Adapter<StickerAdapter.StickerViewHolder>() {

    private var sharedImageLoader: ImageLoader? = null

    private fun getImageLoader(context: Context): ImageLoader {
        return sharedImageLoader ?: ImageLoader.Builder(context.applicationContext)
            .components {
                if (Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
            .also { sharedImageLoader = it }
    }

    class StickerViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val imgSticker: ImageView = view.findViewById(R.id.imgSticker)
        val tvGifBadge: TextView = view.findViewById(R.id.tvGifBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StickerViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_sticker, parent, false)
        return StickerViewHolder(view)
    }

    override fun onBindViewHolder(holder: StickerViewHolder, position: Int) {
        val file = stickerFiles[position]
        val loader = getImageLoader(holder.itemView.context)

        holder.imgSticker.load(file, loader)
        holder.tvGifBadge.visibility = if (file.extension.equals("gif", ignoreCase = true)) {
            View.VISIBLE
        } else {
            View.GONE
        }

        holder.itemView.setOnClickListener { view ->
            view.animate()
                .scaleX(0.90f)
                .scaleY(0.90f)
                .setDuration(70)
                .withEndAction {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(70).start()
                }
                .start()
            onStickerClick(file)
        }

        holder.itemView.setOnLongClickListener {
            onStickerLongClick?.invoke(file)
            true
        }
    }

    override fun getItemCount(): Int = stickerFiles.size

    fun updateData(newFiles: List<File>) {
        stickerFiles = newFiles
        notifyDataSetChanged()
    }
}