package com.pixelkarma.picpop

import java.text.Collator

internal fun Iterable<String>.alphabetical(): List<String> = sortedWith(Collator.getInstance())

internal data class FolderChange(
    val folders:List<String>,
    val affected:Set<String>,
    val destination:String?
)

// Empty string is Home. Only an explicit null destination deletes projects.
internal fun folderChange(folders:List<String>, locations:Map<String,String>, source:String,
                          destination:String?, rename:Boolean=false):FolderChange {
    require(source.isNotBlank() && source in folders)
    val remaining=folders-source
    val next=if (rename) {
        require(!destination.isNullOrBlank() && destination !in folders)
        remaining+destination
    } else {
        require(destination.isNullOrEmpty() || destination in remaining)
        remaining
    }
    return FolderChange(next.alphabetical(),locations.filterValues { it==source }.keys,destination)
}
