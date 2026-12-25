import {handlerHeaders} from '../lib/common.js';
export default function(req,res){handlerHeaders(res);return res.status(200).json({ok:true,service:'observatory-sync',schema:1});}
