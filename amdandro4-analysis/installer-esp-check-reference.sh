#!/bin/sh
# ============================================================================
# REFERENCE EXCERPT (not AmdAndro4's own file — comparison evidence only)
# Source: BlissOS/bootable_newinstaller, install/scripts/1-install
# Commit: bec189cd65d7a789ee3f0242e9df7f4296368ee7, lines 1004-1049 (make_esp)
# Original author: Chih-Wei Huang <cwhuang@linux.org.tw> (Android-x86 project)
#                       Modified by BlissLabs & Contributors — GPL (see header
#                       of the original file: "We explicitly grant the right
#                       to use the scripts with Android-x86 project.")
# URL: https://github.com/BlissOS/bootable_newinstaller/blob/bec189cd65d7a789ee3f0242e9df7f4296368ee7/install/scripts/1-install#L1004-L1049
#
# WHY THIS FILE IS HERE:
# AmdAndro4-এর reported error "This is not an EFI System Partition, please
# check again" হুবহু এই make_esp() ফাংশনের line 1045-এর dialog। তাই AmdAndro4
# সম্ভবত এই একই installer lineage ব্যবহার করে। ISO হাতে পেলে AmdAndro4-এর
# নিজের 1-install স্ক্রিপ্টের সাথে এই excerpt মিলিয়ে নিশ্চিত করা হবে।
#
# KEY POINT (line 1006-1009): ESP চেনার একমাত্র উপায় হলো
#   fdisk -l | grep "EFI System"          (GPT: type GUID ef00 হলে fdisk এই লেখা ছাপে)
#   fdisk -l | grep "EFI (FAT-12/16/32)"  (MBR: type byte 0xEF হলে এই লেখা ছাপে)
# পার্টিশনের ভেতরে Windows/Linux EFI ফাইল আছে কিনা তা এখানে আদৌ দেখা হয় না।
# তাই FAT32 পার্টিশনে EFI ফোল্ডার থাকলেও, পার্টিশন টাইপ ef00/0xEF না হলে
# (অথবা এই ISO-র fdisk-এর আউটপুট ফরম্যাট আলাদা হলে) এররটা আসবে।
# ============================================================================

make_esp()
{
	ESP_CHECK_GPT=$( fdisk -l | grep "EFI System" | grep "/dev/$1" | awk '{ print $1 }' )
	ESP_CHECK_MBR=$( fdisk -l | grep "EFI (FAT-12/16/32)" | grep "/dev/$1" | awk '{ print $1 }' )

	if [ "$ESP_CHECK_GPT" == "/dev/$1" ] || [ "$ESP_CHECK_MBR" == "/dev/$1" ]; then
		local cmd
		echo -e '"Do not re-format" ""\n"fat32 (CAREFUL)" ""' > $menufile
		choose_formatfs  "Choose filesystem" "Please select a filesystem to format $1:"
		case "$choice" in
			*fat32*)
				cmd="mkdosfs -n"
				;;
			*)
				;;
		esac
		if [ -n "$cmd" ]; then		
			dialog --backtitle "$BACK_TITLE" --title " Question " --nook --nocancel --inputbox \
			"\nWould you like to customize the formatted drive name ? 
\n\nYou can change it here or press Enter to skip:" 10 63 "ESP" 2> /tmp/esp_drive_name

			[ -n "$AUTO_INSTALL" ] || dialog --colors --backtitle "$BACK_TITLE" --title " Confirm " --defaultno --yesno \
			"\nYou chose to format $1 to $choice.\n\Z1THE FORMAT PROCESS WILL START IMMEDIATELY. 
ALL DATA IN THIS PARTITION WILL BE LOST.\Zn\n\nAre you sure to format the partition $1?" 10 59
			[ $? -ne 0 ] && return 1
			$cmd `cat /tmp/esp_drive_name` /dev/$1 | awk '{
				# FIXME: very imprecise progress
				if (match($0, "done"))
					printf("%d\n", i+=33)
			}' | progress_bar "Formatting" "Formatting partition $1..."
		else
			[ -n "$AUTO_INSTALL" ] || dialog --backtitle "$BACK_TITLE" --title " Confirm " --defaultno --yesno \
				"\n Are you sure you want to pick $1 as ESP ? \n\n You can always pick again if you choose 'Restart the installer'" 10 75
			[ $? -ne 0 ] && return 1
		fi

		export boot_esp=$1
		export esp_chosen=`cat /sys/block/*/$boot_esp/partition`
		export esp_manual_done=1
	else
		dialog --backtitle "$BACK_TITLE" --title " Error " --nocancel --pause \
		"This is not an EFI System Partition, please check again" 10 41 4
		return 1
	fi

}
